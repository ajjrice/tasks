package org.tasks.caldav.settings

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tasks.filters.mapFromSerializedString
import org.tasks.filters.mapToSerializedString

/**
 * M1c.3 gate tests (G5): closed-world reference codec round-trips and fail-closed refusals.
 * Round-trip equivalence is asserted on the PARSED maps — segment order in the serialized blob
 * is a HashMap artifact, and consumers (`TaskCreator`) parse order-independently, so
 * `valuesForNewTasks` identity means map equality.
 */
class FilterRefCodecTest {

    private class FakeResolver(
        private val accounts: Map<String, String> = mapOf("cal-1" to "acct-A"),
        private val localCalendars: Set<String> = setOf("cal-1"),
        private val sync: Map<String, String> = emptyMap(),
    ) : FilterRefResolver {
        override fun accountUuidForCalendar(calendarUuid: String): String? = accounts[calendarUuid]
        override fun calendarExists(calendarUuid: String): Boolean = calendarUuid in localCalendars
        override fun syncUuidForCalendar(calendarUuid: String): String? = sync[calendarUuid]
        override fun calendarUuidForSyncUuid(syncUuid: String): String? = sync.entries.firstOrNull { it.value == syncUuid }?.key
    }

    private fun encoded(vararg pairs: Pair<String, String>): RefEncode.Encoded {
        val map = LinkedHashMap<String, Any>()
        pairs.forEach { (key, value) -> map[key] = value }
        val blob = mapToSerializedString(map)
        val result = FilterRefCodec.encodeValues(blob, FakeResolver())
        assertTrue("expected encode to succeed: $result", result is RefEncode.Encoded)
        return result as RefEncode.Encoded
    }

    @Test
    fun listReferenceRoundTripsWithAccountPairing() {
        val enc = encoded("caldav" to "cal-1")
        val wire = enc.values["caldav"] as JsonObject
        assertEquals("list", wire["ref"]!!.toString().trim('"'))
        assertEquals("acct-A", wire["acct"]!!.toString().trim('"'))
        assertEquals("cal-1", wire["uuid"]!!.toString().trim('"'))

        val dec = FilterRefCodec.decodeValues(enc.values, FakeResolver())
        assertTrue(dec is RefDecode.Decoded)
        dec as RefDecode.Decoded
        assertEquals(emptyList<String>(), dec.warnings)
        assertEquals(mapOf("caldav" to "cal-1"), mapFromSerializedString(dec.valuesBlob))
    }

    @Test
    fun syncAdoptedReferenceTravelsAsSyncUuid() {
        val resolver = FakeResolver(sync = mapOf("cal-1" to "sync-9"))
        val blob = mapToSerializedString(mapOf("caldav" to "cal-1"))
        val enc = FilterRefCodec.encodeValues(blob, resolver) as RefEncode.Encoded
        val wire = enc.values["caldav"] as JsonObject
        assertEquals("sync-9", wire["uuid"]!!.toString().trim('"'))
        assertTrue(enc.warnings.isEmpty())

        // peer device with its OWN local uuid behind the same adopted identity resolves it
        val peer = FakeResolver(
            accounts = mapOf("cal-B" to "acct-A"),
            localCalendars = setOf("cal-B"),
            sync = mapOf("cal-B" to "sync-9"),
        )
        val dec = FilterRefCodec.decodeValues(enc.values, peer) as RefDecode.Decoded
        assertEquals(emptyList<String>(), dec.warnings)
        assertEquals(mapOf("caldav" to "cal-B"), mapFromSerializedString(dec.valuesBlob))
    }

    @Test
    fun unadoptedReferenceEncodesLocalIdWithWarning() {
        val blob = mapToSerializedString(mapOf("caldav" to "cal-1"))
        val enc = FilterRefCodec.encodeValues(blob, FakeResolver()) as RefEncode.Encoded
        val wire = enc.values["caldav"] as JsonObject
        assertEquals("cal-1", wire["uuid"]!!.toString().trim('"'))
        assertTrue(enc.warnings.any { "cross-device identity" in it })
    }

    @Test
    fun unknownSyncUuidLandsHollow() {
        val blob = mapToSerializedString(mapOf("caldav" to "cal-1"))
        val enc = FilterRefCodec.encodeValues(blob, FakeResolver(sync = mapOf("cal-1" to "sync-9"))) as RefEncode.Encoded
        // device without the calendar (or its handshake) at all: stands as-is + hollow warning
        val dec = FilterRefCodec.decodeValues(enc.values, FakeResolver(localCalendars = emptySet())) as RefDecode.Decoded
        assertEquals(mapOf("caldav" to "sync-9"), mapFromSerializedString(dec.valuesBlob))
        assertTrue(dec.warnings.any { "hollow" in it })
    }

    @Test
    fun tagReferenceKeepsNameIdentity() {
        val enc = encoded("tags-tag" to "garden")
        assertEquals("garden", (enc.values["tags-tag"] as JsonPrimitive).content)
        val dec = FilterRefCodec.decodeValues(enc.values, FakeResolver()) as RefDecode.Decoded
        assertEquals(mapOf("tags-tag" to "garden"), mapFromSerializedString(dec.valuesBlob))
    }

    @Test
    fun permaSqlTokensPassThroughVerbatim() {
        val enc = encoded("dueDate" to "EODT()", "hideUntil" to "NOW()", "importance" to "3")
        assertTrue(enc.warnings.isEmpty())
        assertEquals("EODT()", (enc.values["dueDate"] as JsonPrimitive).content)
        val dec = FilterRefCodec.decodeValues(enc.values, FakeResolver()) as RefDecode.Decoded
        assertEquals(
            mapOf("dueDate" to "EODT()", "hideUntil" to "NOW()", "importance" to "3"),
            mapFromSerializedString(dec.valuesBlob),
        )
    }

    @Test
    fun numericLiteralDueDatePassesThrough() {
        // Legacy pre-resolved wall-clock literal (R1: LIT, portable) — not pre-resolved further.
        val enc = encoded("dueDate" to "1701234567890")
        val dec = FilterRefCodec.decodeValues(enc.values, FakeResolver()) as RefDecode.Decoded
        assertEquals(mapOf("dueDate" to "1701234567890"), mapFromSerializedString(dec.valuesBlob))
    }

    @Test
    fun unknownValuesKeyRefusesTheLane() {
        val blob = mapToSerializedString(mapOf<String, Any>("caldav" to "cal-1", "widgetId" to "7"))
        val result = FilterRefCodec.encodeValues(blob, FakeResolver())
        assertTrue("expected Rejected, got $result", result is RefEncode.Rejected)
        assertTrue((result as RefEncode.Rejected).reason.contains("widgetId"))
    }

    @Test
    fun nonStringSegmentTypeRefusesTheLane() {
        // The named G5 channel: Int/Long row-id segments (types i/d/l/b).
        val result = FilterRefCodec.encodeValues("caldav|scal-1|count|i7|", FakeResolver())
        assertTrue("expected Rejected, got $result", result is RefEncode.Rejected)
        assertTrue((result as RefEncode.Rejected).reason.contains("count"))
    }

    @Test
    fun placeKeyDroppedWithWarning() {
        // cal-1 carries its adopted D9 identity so the only warning left is the place drop
        val blob = mapToSerializedString(mapOf<String, Any>("place" to "local-place-uid", "caldav" to "cal-1"))
        val enc = FilterRefCodec.encodeValues(blob, FakeResolver(sync = mapOf("cal-1" to "sync-1"))) as RefEncode.Encoded
        assertFalse("place" in enc.values)
        assertEquals(1, enc.warnings.size)
        assertTrue(enc.warnings[0].contains("place"))
        val dec = FilterRefCodec.decodeValues(enc.values, FakeResolver()) as RefDecode.Decoded
        assertEquals(mapOf("caldav" to "sync-1"), mapFromSerializedString(dec.valuesBlob))
    }

    @Test
    fun gtasksKeyDroppedWithWarning() {
        val enc = encoded("gtasks" to "legacy-google-list")
        assertTrue(enc.values.isEmpty())
        assertTrue(enc.warnings[0].contains("gtasks"))
    }

    @Test
    fun unpairedCalendarEncodesWithWarningButNotRefusal() {
        val blob = mapToSerializedString(mapOf<String, Any>("caldav" to "cal-unknown"))
        val result = FilterRefCodec.encodeValues(blob, FakeResolver()) as RefEncode.Encoded
        // unknown calendar: unpaired AND without adopted D9 identity — two warnings, no refusal
        assertEquals(2, result.warnings.size)
        assertTrue(result.warnings.any { "not paired" in it })
        assertTrue(result.warnings.any { "cross-device identity" in it })
        val wire = result.values["caldav"] as JsonObject
        assertNull(wire["acct"]) // unpaired: no account pairing available on this device
        assertEquals("cal-unknown", (wire["uuid"] as JsonPrimitive).content)
    }

    @Test
    fun danglingListRefDecodesWithHollowWarning() {
        // DD7: lands anyway, renders hollow, warns — never rejects at apply.
        val wire = buildJsonObject {
            put("caldav", buildJsonObject {
                put("ref", "list")
                put("acct", "acct-A")
                put("uuid", "cal-missing")
            })
        }
        val dec = FilterRefCodec.decodeValues(wire, FakeResolver(localCalendars = setOf("cal-1")))
        assertTrue(dec is RefDecode.Decoded)
        dec as RefDecode.Decoded
        assertEquals(1, dec.warnings.size)
        assertTrue(dec.warnings[0].contains("hollow"))
        assertEquals(mapOf("caldav" to "cal-missing"), mapFromSerializedString(dec.valuesBlob))
    }

    @Test
    fun escapedPipeInTagValueSurvivesRoundTrip() {
        val blob = "tags-tag|sa!PIPE!b|"
        val enc = FilterRefCodec.encodeValues(blob, FakeResolver()) as RefEncode.Encoded
        assertEquals("a|b", (enc.values["tags-tag"] as JsonPrimitive).content)
        val dec = FilterRefCodec.decodeValues(enc.values, FakeResolver()) as RefDecode.Decoded
        assertEquals(mapOf("tags-tag" to "a|b"), mapFromSerializedString(dec.valuesBlob))
    }

    @Test
    fun emptyAndNullValuesRoundTrip() {
        val nullEnc = FilterRefCodec.encodeValues(null, FakeResolver()) as RefEncode.Encoded
        assertTrue(nullEnc.values.isEmpty())
        val emptyDec = FilterRefCodec.decodeValues(nullEnc.values, FakeResolver()) as RefDecode.Decoded
        assertEquals("", emptyDec.valuesBlob)
        val nullDec = FilterRefCodec.decodeValues(null, FakeResolver()) as RefDecode.Decoded
        assertEquals("", nullDec.valuesBlob)
    }

    @Test
    fun unknownRefTypeOnWireRefusesApply() {
        val wire = buildJsonObject {
            put("caldav", buildJsonObject {
                put("ref", "place")
                put("uuid", "x")
            })
        }
        val dec = FilterRefCodec.decodeValues(wire, FakeResolver())
        assertTrue("expected Rejected, got $dec", dec is RefDecode.Rejected)
    }

    @Test
    fun malformedWireValueRefusesApply() {
        val wire = buildJsonObject {
            put("importance", buildJsonObject { put("nested", "nope") })
        }
        val dec = FilterRefCodec.decodeValues(wire, FakeResolver())
        assertTrue("expected Rejected, got $dec", dec is RefDecode.Rejected)
    }

    @Test
    fun criterionCatalogAcceptsKnownIdentifiers() {
        val criterion = listOf(
            "caldavlist|cal-1|My Tasks|2|select _id from tasks where cd_calendar = 'cal-1'",
            "tag_is|garden|garden|2|select _id from tasks where tags.name = 'garden'",
            "dueDate|EODT()|Tomorrow|2|select _id from tasks where dueDate <= EODT()",
            "title|fix|fix|0|select _id from tasks where title like '%fix%'",
        ).joinToString("\n")
        assertNull(FilterRefCodec.validateCriterion(criterion))
        assertNull(FilterRefCodec.validateCriterion(null))
        assertNull(FilterRefCodec.validateCriterion(""))
    }

    @Test
    fun criterionRowWithUnclassifiedIdentifierRefuses() {
        val reason = FilterRefCodec.validateCriterion("widget|v|t|0|select 1")
        assertNotNull(reason)
        assertTrue(reason!!.contains("widget"))
    }

    @Test
    fun malformedCriterionRowRefuses() {
        assertNotNull(FilterRefCodec.validateCriterion("dueDate|0|Any"))
        assertNotNull(FilterRefCodec.validateCriterion("dueDate|0|Any|2|select 1\n\n\t\ndueDate|0|Any|2|select 1"))
    }

    @Test
    fun criterionSqlFieldMayContainPipes() {
        // The sql field is raw template text (only fields 0..2 are !PIPE!-escaped); user text can
        // legitimately embed pipes — rows split with limit 5 and the identifier check stays exact.
        val criterion = "title|a|A|0|select x from t where title like '%|%|%'"
        assertNull(FilterRefCodec.validateCriterion(criterion))
    }

    @Test
    fun fullEntryValuesForNewTasksIdenticalAfterRoundTrip() {
        // G5 tripwire (blob part): create A -> encode -> apply B -> valuesForNewTasks identical.
        val original = linkedMapOf<String, Any>(
            "caldav" to "cal-1",
            "tags-tag" to "chickens",
            "dueDate" to "EOD()",
            "importance" to "2",
        )
        val blob = mapToSerializedString(original)
        val enc = FilterRefCodec.encodeValues(blob, FakeResolver()) as RefEncode.Encoded
        val dec = FilterRefCodec.decodeValues(enc.values, FakeResolver()) as RefDecode.Decoded
        val applied = mapFromSerializedString(dec.valuesBlob)
        assertEquals(mapFromSerializedString(blob), applied)
    }
}
