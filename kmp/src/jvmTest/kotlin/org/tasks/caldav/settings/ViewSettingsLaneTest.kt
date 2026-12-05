package org.tasks.caldav.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tasks.InMemoryDataStore
import org.tasks.preferences.FilterPreferences
import org.tasks.preferences.TasksPreferences

class FakeViewKeyValidator(
    override var filterUuids: Set<String> = emptySet(),
    override var calendarUuids: Set<String> = emptySet(),
) : ViewKeyValidator {
    override suspend fun refresh() = Unit
}

class ViewSettingsLaneTest {

    private val store = InMemoryDataStore()
    private val prefs = TasksPreferences(store)
    private val validator = FakeViewKeyValidator()
    private val log = SettingsSyncLog()
    private val tombstones = ViewTombstones(prefs)
    private val lane = ViewSettingsLane(prefs, validator, tombstones, log)

    private suspend fun setInt(name: String, value: Int) = prefs.set(intPreferencesKey(name), value)
    private suspend fun setBool(name: String, value: Boolean) = prefs.set(booleanPreferencesKey(name), value)
    private suspend fun setTs(name: String, value: Long) = prefs.set(longPreferencesKey(name), value)
    private suspend fun data() = store.data.first()

    // ---------- localModel ----------

    @Test
    fun entriesCarryOnlyPresentKeysAndStamps() = runBlocking {
        validator.filterUuids = setOf("abc")
        setInt("filter_sort_custom_abc_sort_mode", 2)
        setBool("filter_sort_custom_abc_completed_at_bottom", false)
        setTs("filter_sort_custom_abc_ts", 500)
        setInt("filter_sort_builtin_today_sort_mode", 1)
        setTs("filter_sort_builtin_today_ts", 800)

        val model = lane.localModel()!!
        assertEquals(800L, (model["ts"] as JsonPrimitive).long)
        val entries = model["entries"] as JsonArray
        assertEquals(2, entries.size)
        val custom = entries
            .map { it as JsonObject }
            .first { (it["uuid"] as JsonPrimitive).content == "custom_abc" }
        assertEquals(500L, (custom["ts"] as JsonPrimitive).long)
        val values = custom["values"]!!.jsonObject
        assertEquals(2, values.size)
        assertEquals(2, values["sort_mode"]!!.jsonPrimitive.int)
        assertEquals(false, values["completed_at_bottom"]!!.jsonPrimitive.boolean)
        // absent keys are never materialised
        assertNull(values["group_mode"])
    }

    @Test
    fun missingStampTravelsAsZero() = runBlocking {
        validator.calendarUuids = setOf("111111")
        setInt("filter_sort_list_111111_sort_mode", 4)
        val model = lane.localModel()!!
        val entry = (model["entries"] as JsonArray).first() as JsonObject
        assertEquals(0L, (entry["ts"] as JsonPrimitive).long)
    }

    @Test
    fun emptyOrStampOnlyStateIsNoModel() = runBlocking {
        validator.filterUuids = setOf("abc")
        assertNull(lane.localModel())
        setTs("filter_sort_custom_abc_ts", 500) // stamp without keys says nothing
        assertNull(lane.localModel())
    }

    @Test
    fun allowlistShapes() = runBlocking {
        validator.filterUuids = setOf("abc")
        validator.calendarUuids = setOf("111111")
        setInt("filter_sort_custom_abc_sort_mode", 1) // owner exists: IN
        setInt("filter_sort_custom_gone_sort_mode", 1) // owner deleted: OUT
        setInt("filter_sort_list_111111_sort_mode", 1) // IN
        setInt("filter_sort_list_acct1_111111_sort_mode", 1) // pre-rekey orphan: OUT
        setInt("filter_sort_builtin_today_sort_mode", 1) // static name: IN
        setInt("filter_sort_builtin_bogus_sort_mode", 1) // unknown builtin: OUT
        setInt("filter_sort_My Debug Filter_sort_mode", 1) // title shape: OUT
        setInt("filter_sort_unknown_12345_sort_mode", 1) // garbage shape: OUT
        setInt("filter_sort_place_uid7_sort_mode", 1) // pass-through
        setInt("filter_sort_tag_remote9_sort_mode", 1) // pass-through

        val model = lane.localModel()!!
        val keys = (model["entries"] as JsonArray)
            .map { ((it as JsonObject)["uuid"] as JsonPrimitive).content }
            .toSet()
        assertEquals(
            setOf("custom_abc", "list_111111", "builtin_today", "place_uid7", "tag_remote9"),
            keys,
        )
    }

    @Test
    fun underscoresInsideFilterKeyParseViaClosedSuffixSet() = runBlocking {
        validator.calendarUuids = setOf("MTVj_6g_iScy")
        setBool("filter_sort_list_MTVj_6g_iScy_completed_at_bottom", true)
        setTs("filter_sort_list_MTVj_6g_iScy_ts", 77)
        val model = lane.localModel()!!
        val entry = (model["entries"] as JsonArray).first() as JsonObject
        assertEquals("list_MTVj_6g_iScy", (entry["uuid"] as JsonPrimitive).content)
        assertEquals(77L, (entry["ts"] as JsonPrimitive).long)
        assertEquals(
            true,
            entry["values"]!!.jsonObject["completed_at_bottom"]!!.jsonPrimitive.boolean,
        )
    }

    // ---------- applyMerged ----------

    private fun entry(filterKey: String, ts: Long?, block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        buildJsonObject {
            put("uuid", filterKey)
            put("values", buildJsonObject(block))
            if (ts != null) put("ts", ts)
        }

    @Test
    fun applyWritesValuesAndServerStamp() = runBlocking {
        validator.filterUuids = setOf("abc")
        lane.applyMerged(
            buildJsonObject {
                put(
                    "entries",
                    buildJsonArray {
                        add(entry("custom_abc", 500L) { put("sort_mode", 2); put("sort_ascending", true) })
                    },
                )
            },
        )
        val data = data()
        assertEquals(2, data[intPreferencesKey("filter_sort_custom_abc_sort_mode")])
        assertEquals(true, data[booleanPreferencesKey("filter_sort_custom_abc_sort_ascending")])
        assertEquals(500L, data[longPreferencesKey("filter_sort_custom_abc_ts")])
    }

    @Test
    fun applyIsFullEntryReplaceRemovingStaleKeys() = runBlocking {
        validator.filterUuids = setOf("abc")
        setInt("filter_sort_custom_abc_sort_mode", 9)
        setInt("filter_sort_custom_abc_group_mode", 8) // not in the entry -> must be removed
        lane.applyMerged(
            buildJsonObject {
                put(
                    "entries",
                    buildJsonArray { add(entry("custom_abc", 500L) { put("sort_mode", 2) }) },
                )
            },
        )
        val data = data()
        assertEquals(2, data[intPreferencesKey("filter_sort_custom_abc_sort_mode")])
        assertNull(data[intPreferencesKey("filter_sort_custom_abc_group_mode")])
    }

    @Test
    fun applyThenLocalModelIsByteCleanRoundTrip() = runBlocking {
        validator.filterUuids = setOf("abc")
        val merged = buildJsonObject {
            put("version", 1)
            put("ts", 500L)
            put(
                "entries",
                buildJsonArray {
                    add(entry("custom_abc", 500L) { put("sort_mode", 2); put("completed_at_bottom", true) })
                },
            )
        }
        lane.applyMerged(merged)
        val rederived = lane.localModel()!!
        // envelope ts + entry + values reproduce the server blob exactly (DD5 echo suppression)
        assertEquals(500L, (rederived["ts"] as JsonPrimitive).long)
        val entry = (rederived["entries"] as JsonArray).first() as JsonObject
        assertEquals(500L, (entry["ts"] as JsonPrimitive).long)
        assertEquals(
            (merged["entries"] as JsonArray).first()!!
                .jsonObject["values"]!!.jsonObject,
            entry["values"]!!.jsonObject,
        )
    }

    @Test
    fun applySkipsEntriesForMissingOwners() = runBlocking {
        validator.filterUuids = emptySet()
        lane.applyMerged(
            buildJsonObject {
                put(
                    "entries",
                    buildJsonArray { add(entry("custom_gone", 500L) { put("sort_mode", 2) }) },
                )
            },
        )
        assertNull(data()[intPreferencesKey("filter_sort_custom_gone_sort_mode")])
        assertTrue(log.snapshot().any { it.text.contains("unaccepted key shape") })
    }

    @Test
    fun applyFailsClosedOnUnknownSuffixAndWrongType() = runBlocking {
        validator.filterUuids = setOf("abc")
        lane.applyMerged(
            buildJsonObject {
                put(
                    "entries",
                    buildJsonArray {
                        add(entry("custom_abc", 500L) { put("widget_id", 1) })
                        add(entry("builtin_today", 600L) { put("sort_mode", "not-an-int") })
                    },
                )
            },
        )
        val data = data()
        assertNull(data[intPreferencesKey("filter_sort_custom_abc_widget_id")])
        assertNull(data[intPreferencesKey("filter_sort_builtin_today_sort_mode")])
        val warnings = log.snapshot().map { it.text }
        assertTrue(warnings.any { it.contains("unknown suffix") })
        assertTrue(warnings.any { it.contains("non-int value") })
    }

    @Test
    fun applyRemovesStampWhenEntryCarriesNone() = runBlocking {
        validator.filterUuids = setOf("abc")
        setTs("filter_sort_custom_abc_ts", 999)
        lane.applyMerged(
            buildJsonObject {
                put(
                    "entries",
                    buildJsonArray { add(entry("custom_abc", null) { put("sort_mode", 3) }) },
                )
            },
        )
        val data = data()
        assertEquals(3, data[intPreferencesKey("filter_sort_custom_abc_sort_mode")])
        assertNull(data[longPreferencesKey("filter_sort_custom_abc_ts")])
    }

    @Test
    fun applyIsIdempotent() = runBlocking {
        validator.filterUuids = setOf("abc")
        val merged = buildJsonObject {
            put(
                "entries",
                buildJsonArray { add(entry("custom_abc", 500L) { put("sort_mode", 2) }) },
            )
        }
        lane.applyMerged(merged)
        val first = data().asMap().toSortedMap(compareBy { it.name })
        lane.applyMerged(merged)
        val second = data().asMap().toSortedMap(compareBy { it.name })
        assertEquals(first, second)
    }

    @Test
    fun wireNameAndPullBefore() {
        assertEquals(LaneWire.LIST_VIEW_SETTINGS, lane.wireName)
        assertEquals(listOf(LaneWire.FILTER_SETTINGS), lane.pullBefore)
        assertEquals(LaneBlobs.Kind.ENTRIES, lane.kind)
    }

    // ---------- tombstones ----------

    @Test
    fun teardownExtensionStampsTombstoneAndModelEmitsIt() = runBlocking {
        validator.calendarUuids = setOf("111111")
        setInt("filter_sort_list_111111_sort_mode", 2)
        setTs("filter_sort_list_111111_ts", 400)
        with(FilterPreferences.Companion) { prefs.delete("list_111111") }

        assertEquals(1, tombstones.load().size)
        val model = lane.localModel()!!
        val entry = (model["entries"] as JsonArray).first() as JsonObject
        assertEquals("list_111111", (entry["uuid"] as JsonPrimitive).content)
        assertEquals("true", (entry["deleted"] as JsonPrimitive).content)
        assertTrue((entry["ts"] as JsonPrimitive).long >= 400L)
    }

    @Test
    fun tombOnlyStateIsAModelDeletionsMustTravel() = runBlocking {
        tombstones.put("custom_abc", 900)
        val model = lane.localModel()!!
        val entry = (model["entries"] as JsonArray).first() as JsonObject
        assertEquals("true", (entry["deleted"] as JsonPrimitive).content)
        assertEquals(900L, (entry["ts"] as JsonPrimitive).long)
        assertEquals(900L, (model["ts"] as JsonPrimitive).long)
    }

    @Test
    fun liveStateSuppressesStaleLocalTombstoneInModel() = runBlocking {
        validator.filterUuids = setOf("abc")
        tombstones.put("custom_abc", 100)
        setInt("filter_sort_custom_abc_sort_mode", 2) // re-created after delete
        val model = lane.localModel()!!
        val entries = model["entries"] as JsonArray
        assertEquals(1, entries.size)
        assertNull((entries.first() as JsonObject)["deleted"])
    }

    @Test
    fun applyTombstoneDropsKeysAndMirrorsSidecar() = runBlocking {
        setInt("filter_sort_custom_abc_sort_mode", 2)
        setTs("filter_sort_custom_abc_ts", 400)
        lane.applyMerged(
            buildJsonObject {
                put(
                    "entries",
                    buildJsonArray {
                        add(
                            buildJsonObject {
                                put("uuid", "custom_abc")
                                put("deleted", true)
                                put("ts", 700L)
                            },
                        )
                    },
                )
            },
        )
        val data = data()
        assertNull(data[intPreferencesKey("filter_sort_custom_abc_sort_mode")])
        assertNull(data[longPreferencesKey("filter_sort_custom_abc_ts")])
        assertEquals(700L, tombstones.load()["custom_abc"])
        // echo-clean: re-derived model matches the applied tombstone
        val model = lane.localModel()!!
        val entry = (model["entries"] as JsonArray).first() as JsonObject
        assertEquals(700L, (entry["ts"] as JsonPrimitive).long)
        assertEquals("true", (entry["deleted"] as JsonPrimitive).content)
    }

    @Test
    fun applyLiveEntryClearsLocalTombstone() = runBlocking {
        validator.filterUuids = setOf("abc")
        tombstones.put("custom_abc", 100)
        lane.applyMerged(
            buildJsonObject {
                put(
                    "entries",
                    buildJsonArray { add(entry("custom_abc", 500L) { put("sort_mode", 2) }) },
                )
            },
        )
        assertTrue(tombstones.load().isEmpty())
    }

    @Test
    fun applyReapsTombstonesTheMergeDropped() = runBlocking {
        tombstones.put("custom_gone", 100)
        lane.applyMerged(buildJsonObject { put("entries", buildJsonArray { }) })
        assertTrue(tombstones.load().isEmpty())
    }
}
