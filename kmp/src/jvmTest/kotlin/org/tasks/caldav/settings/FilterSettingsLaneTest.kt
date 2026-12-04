package org.tasks.caldav.settings

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tasks.InMemoryDataStore
import org.tasks.data.NO_ORDER
import org.tasks.data.dao.FilterDao
import org.tasks.data.entity.Filter
import org.tasks.filters.mapFromSerializedString
import org.tasks.filters.mapToSerializedString
import org.tasks.preferences.TasksPreferences

/**
 * M1d.1: filter-settings lane semantics. Covers the plan's named risks:
 * G5 fail-closed serialize, DD7 hollow/drop warnings, DD6 per-entry LWW,
 * tombstone doctrine (G1), reap-on-absent, order application preserving row ts,
 * and the DD5 echo-suppression round trip (apply server model → local model
 * canonicalizes byte-identical, so the lane never re-pushes an adoption).
 */
class FilterSettingsLaneTest {

    // ---------- fakes ----------

    private class FakeFilterDao(initial: List<Filter> = emptyList()) : FilterDao {
        val rows = initial.toMutableList()
        var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1
        var updateCount = 0

        override suspend fun update(filter: Filter) {
            updateCount++
            val idx = rows.indexOfFirst { it.id == filter.id }
            check(idx >= 0) { "update of missing row ${filter.id}" }
            rows[idx] = filter
        }

        override suspend fun delete(id: Long) {
            rows.removeAll { it.id == id }
        }

        override suspend fun delete(filter: Filter) = delete(filter.id)

        override suspend fun getByName(title: String): Filter? = rows.firstOrNull { it.title == title }

        override suspend fun insert(filter: Filter): Long {
            val id = nextId++
            rows += filter.copy(id = id)
            return id
        }

        override suspend fun getFilters(): List<Filter> = rows.toList()

        override suspend fun getById(id: Long): Filter? = rows.firstOrNull { it.id == id }

        override suspend fun getByUuid(uuid: String): Filter? = rows.firstOrNull { it.uuid == uuid }

        override suspend fun resetOrders(ts: Long) {
            rows.replaceAll { it.copy(order = NO_ORDER, ts = ts) }
        }

        override suspend fun setOrder(id: Long, order: Int, ts: Long) {
            val idx = rows.indexOfFirst { it.id == id }
            if (idx >= 0) rows[idx] = rows[idx].copy(order = order, ts = ts)
        }
    }

    private class FakeResolver(
        private val accounts: Map<String, String> = mapOf("cal-1" to "acct-A"),
        private val localCalendars: Set<String> = setOf("cal-1"),
    ) : FilterRefResolver {
        override fun accountUuidForCalendar(calendarUuid: String): String? = accounts[calendarUuid]
        override fun calendarExists(calendarUuid: String): Boolean = calendarUuid in localCalendars
    }

    private class Fixture(initial: List<Filter> = emptyList()) {
        val dao = FakeFilterDao(initial)
        val log = SettingsSyncLog()
        val tombstones = FilterTombstones(TasksPreferences(InMemoryDataStore()))
        val lane = FilterSettingsLane(dao, FakeResolver(), tombstones, log)

        fun warns(): List<String> =
            log.snapshot().filter { it.level != SettingsSyncLog.Level.INFO }.map { it.text }
    }

    // Real FilterCriteria.serialize column format: identifier|value|text|type|sql (5 fields).
    private val CRITERION = "caldavlist|cal-1|Calendar|0|"
    private val BAD_CRITERION = "made_up_criterion|v|t|0|s"

    private fun filter(
        id: Long,
        uuid: String?,
        title: String = "f$id",
        values: String? = mapToSerializedString(mapOf("caldav" to "cal-1")),
        criterion: String? = CRITERION,
        color: Int? = 0,
        order: Int = NO_ORDER,
        ts: Long = 1_000L,
    ) = Filter(
        id = id,
        title = title,
        sql = null,
        values = values,
        criterion = criterion,
        color = color,
        icon = null,
        order = order,
        uuid = uuid,
        ts = ts,
    )

    private fun entries(model: JsonObject) = model["entries"]!!.jsonArray.map { it.jsonObject }
    private fun entryOf(model: JsonObject, uuid: String): JsonObject? =
        entries(model).firstOrNull { it["uuid"]?.jsonPrimitive?.content == uuid }

    private fun order(model: JsonObject): List<String> =
        model["order"]!!.jsonArray.map { it.jsonPrimitive.content }

    // ---------- localModel ----------

    @Test
    fun emptyLaneHasNoLocalModel() = runBlocking {
        val f = Fixture()
        assertNull(f.lane.localModel())
    }

    @Test
    fun localModelShape() = runBlocking {
        val f = Fixture(
            listOf(
                filter(1, "u-1", title = "Inbox refs", order = 0, ts = 400),
                filter(2, "u-2", title = "Later", order = 1, ts = 700),
            ),
        )
        val model = f.lane.localModel()!!
        assertEquals(1, model["version"]!!.jsonPrimitive.int)
        assertEquals(700L, model["ts"]!!.jsonPrimitive.longOrNull) // lane ts = max entry ts
        assertEquals(listOf("u-1", "u-2"), order(model))
        val e = entryOf(model, "u-1")!!
        assertEquals("Inbox refs", e["title"]!!.jsonPrimitive.content)
        assertEquals(CRITERION, e["criterion"]!!.jsonPrimitive.content)
        assertEquals(400L, e["ts"]!!.jsonPrimitive.longOrNull)
        // color 0 omitted; null sql/icon omitted
        assertFalse(e.containsKey("color"))
        assertFalse(e.containsKey("sql"))
        assertFalse(e.containsKey("icon"))
        // caldav reference re-encoded to account+calendar uuid form (DD7)
        val ref = e["values"]!!.jsonObject["caldav"]!!.jsonObject
        assertEquals("list", ref["ref"]!!.jsonPrimitive.content)
        assertEquals("acct-A", ref["acct"]!!.jsonPrimitive.content)
        assertEquals("cal-1", ref["uuid"]!!.jsonPrimitive.content)
    }

    @Test
    fun filterWithoutUuidIsExcludedWithWarning() = runBlocking {
        val f = Fixture(
            listOf(
                filter(1, null, title = "legacy row"),
                filter(2, "u-2"),
            ),
        )
        val model = f.lane.localModel()!!
        assertEquals(setOf("u-2"), entries(model).map { it["uuid"]!!.jsonPrimitive.content }.toSet())
        assertTrue(f.warns().any { "no uuid" in it })
    }

    @Test
    fun unclassifiedValuesKeyRefusesWholeLane() = runBlocking {
        // G5 fail-closed: one unclassifiable key blocks the lane push entirely.
        val f = Fixture(
            listOf(
                filter(1, "u-1"),
                filter(2, "u-2", values = mapToSerializedString(mapOf("mystery" to "42"))),
            ),
        )
        assertNull(f.lane.localModel())
        assertTrue(f.warns().any { "refused" in it && "mystery" in it })
    }

    @Test
    fun unknownCriterionRefusesWholeLane() = runBlocking {
        val f = Fixture(listOf(filter(1, "u-1", criterion = BAD_CRITERION)))
        assertNull(f.lane.localModel())
        assertTrue(f.warns().any { "refused" in it && "made_up_criterion" in it })
    }

    @Test
    fun deviceLocalKeysDroppedWithWarning() = runBlocking {
        val f = Fixture(
            listOf(
                filter(
                    1,
                    "u-1",
                    values = mapToSerializedString(mapOf("caldav" to "cal-1", "place" to "device-uid")),
                ),
            ),
        )
        val model = f.lane.localModel()!!
        val values = entryOf(model, "u-1")!!["values"]!!.jsonObject
        assertFalse(values.containsKey("place"))
        assertTrue(f.warns().any { "place" in it })
    }

    @Test
    fun tombstonesTravelAsDeletedEntries() = runBlocking {
        val f = Fixture(listOf(filter(1, "u-1", ts = 100)))
        f.tombstones.put("u-gone", 900)
        val model = f.lane.localModel()!!
        val tomb = entryOf(model, "u-gone")!!
        assertTrue(tomb["deleted"]!!.jsonPrimitive.content == "true")
        assertEquals(900L, tomb["ts"]!!.jsonPrimitive.longOrNull)
        assertEquals(900L, model["ts"]!!.jsonPrimitive.longOrNull)
    }

    // ---------- applyMerged ----------

    private fun mergedModel(vararg live: JsonObject, order: List<String> = emptyList()) =
        buildJsonObject {
            put("version", 1)
            put("ts", live.maxOfOrNull { (it["ts"] as? JsonPrimitive)?.longOrNull ?: 0L } ?: 0L)
            if (order.isNotEmpty()) put("order", JsonArray(order.map { JsonPrimitive(it) }))
            put("entries", JsonArray(live.toList()))
        }

    private fun liveEntry(uuid: String, ts: Long, title: String = "t-$uuid") = buildJsonObject {
        put("uuid", uuid)
        put("title", title)
        put("criterion", CRITERION)
        put(
            "values",
            buildJsonObject {
                put(
                    "caldav",
                    buildJsonObject {
                        put("ref", "list")
                        put("acct", "acct-A")
                        put("uuid", "cal-1")
                    },
                )
            },
        )
        put("ts", ts)
    }

    private fun tombEntry(uuid: String, ts: Long) = buildJsonObject {
        put("uuid", uuid)
        put("deleted", true)
        put("ts", ts)
    }

    @Test
    fun applyInsertsNewEntryWithServerTs() = runBlocking {
        val f = Fixture()
        f.lane.applyMerged(mergedModel(liveEntry("u-new", 555, title = "From server")))
        val row = f.dao.getByUuid("u-new")!!
        assertEquals("From server", row.title)
        assertEquals(555L, row.ts) // server ts written explicitly (DD5 discipline)
        assertEquals(NO_ORDER, row.order)
        // reference decoded back to the local values blob form
        assertEquals("cal-1", mapFromSerializedString(row.values)["caldav"])
    }

    @Test
    fun applyKeepsLocalWhenRowNewerThanMergeDecision() = runBlocking {
        val f = Fixture(listOf(filter(1, "u-1", title = "local edit", ts = 900)))
        f.lane.applyMerged(mergedModel(liveEntry("u-1", 500, title = "server stale")))
        val row = f.dao.getByUuid("u-1")!!
        assertEquals("local edit", row.title)
        assertEquals(900L, row.ts)
        assertTrue(f.warns().any { "keeping local" in it })
    }

    @Test
    fun applyOfIdenticalContentDoesNotRewriteRow() = runBlocking {
        val f = Fixture(listOf(filter(1, "u-1", title = "From server", ts = 500)))
        f.lane.applyMerged(mergedModel(liveEntry("u-1", 500, title = "From server")))
        assertEquals(0, f.dao.updateCount) // idempotent adoption — no churn, no ts bump
    }

    @Test
    fun applyUpdatesWhenServerContentNewer() = runBlocking {
        val f = Fixture(listOf(filter(1, "u-1", title = "old title", ts = 300)))
        f.lane.applyMerged(mergedModel(liveEntry("u-1", 500, title = "new title")))
        val row = f.dao.getByUuid("u-1")!!
        assertEquals("new title", row.title)
        assertEquals(500L, row.ts)
    }

    @Test
    fun applyTombstoneDeletesRowAndRecordsTombstone() = runBlocking {
        val f = Fixture(listOf(filter(1, "u-1")))
        f.lane.applyMerged(mergedModel(tombEntry("u-1", 800)))
        assertNull(f.dao.getByUuid("u-1"))
        assertEquals(800L, f.tombstones.load()["u-1"])
    }

    @Test
    fun liveEntryClearsLocalTombstone() = runBlocking {
        val f = Fixture()
        f.tombstones.put("u-1", 400) // we deleted it…
        f.lane.applyMerged(mergedModel(liveEntry("u-1", 600))) // …merge chose it live: resurrect
        assertNotNull(f.dao.getByUuid("u-1"))
        assertNull(f.tombstones.load()["u-1"])
    }

    @Test
    fun applyReapsRowsAbsentFromMerge() = runBlocking {
        val f = Fixture(
            listOf(
                filter(1, "u-keep"),
                filter(2, "u-gone"), // deleted converged on every peer — no tombstone left
            ),
        )
        f.lane.applyMerged(mergedModel(liveEntry("u-keep", 500)))
        assertNotNull(f.dao.getByUuid("u-keep"))
        assertNull(f.dao.getByUuid("u-gone"))
    }

    @Test
    fun applyOrderPreservesRowTimestamps() = runBlocking {
        val f = Fixture(
            listOf(
                filter(1, "u-a", order = 0, ts = 500),
                filter(2, "u-b", order = 1, ts = 500),
            ),
        )
        f.lane.applyMerged(
            mergedModel(
                liveEntry("u-a", 500),
                liveEntry("u-b", 500),
                order = listOf("u-b", "u-a"),
            ),
        )
        assertEquals(0, f.dao.getByUuid("u-b")!!.order)
        assertEquals(1, f.dao.getByUuid("u-a")!!.order)
        assertEquals(500L, f.dao.getByUuid("u-b")!!.ts) // DD5 echo suppression: order keeps own ts
        assertEquals(500L, f.dao.getByUuid("u-a")!!.ts)
    }

    @Test
    fun applySkipsUnclassifiableEntryFailClosed() = runBlocking {
        val f = Fixture()
        val bad = buildJsonObject {
            put("uuid", "u-bad")
            put("criterion", BAD_CRITERION)
            put("ts", 500)
        }
        f.lane.applyMerged(mergedModel(bad, liveEntry("u-good", 500)))
        assertNull(f.dao.getByUuid("u-bad"))
        assertNotNull(f.dao.getByUuid("u-good"))
        assertTrue(f.warns().any { "u-bad" in it && "fail closed" in it })
    }

    // ---------- DD5 echo-suppression round trip ----------

    @Test
    fun applyingServerModelLeavesLaneByteIdenticalNoRepush() = runBlocking {
        // Device A produces a model; device B applies it verbatim; B's recomputed local model
        // canonicalizes identical to A's — so the engine's snap comparison finds the lane clean
        // and the adoption is never re-pushed (echo loop prevention).
        val a = Fixture(
            listOf(
                filter(1, "u-1", title = "Alpha", order = 0, ts = 400),
                filter(2, "u-2", title = "Beta", order = 1, ts = 600),
            ),
        )
        val modelA = a.lane.localModel()!!

        val b = Fixture() // empty device B, same accounts/calendars
        b.lane.applyMerged(modelA)

        val modelB = b.lane.localModel()!!
        val canonA = CanonicalJson.encode(LaneBlobs.canonicalize(modelA, LaneBlobs.Kind.ENTRIES))
        val canonB = CanonicalJson.encode(LaneBlobs.canonicalize(modelB, LaneBlobs.Kind.ENTRIES))
        assertEquals(canonA, canonB)
    }

    @Test
    fun applyingServerOrderLeavesLaneByteIdentical() = runBlocking {
        // The order-only adoption variant: B has the same rows in a different drawer order;
        // after applying A's model (whose order array disagrees), B must look byte-identical.
        val a = Fixture(
            listOf(
                filter(1, "u-1", title = "Alpha", order = 0, ts = 400),
                filter(2, "u-2", title = "Beta", order = 1, ts = 600),
            ),
        )
        val modelA = a.lane.localModel()!!

        val b = Fixture(
            listOf(
                filter(10, "u-1", title = "Alpha", order = 1, ts = 400),
                filter(11, "u-2", title = "Beta", order = 0, ts = 600),
            ),
        )
        b.lane.applyMerged(modelA)
        val modelB = b.lane.localModel()!!
        val canonA = CanonicalJson.encode(LaneBlobs.canonicalize(modelA, LaneBlobs.Kind.ENTRIES))
        val canonB = CanonicalJson.encode(LaneBlobs.canonicalize(modelB, LaneBlobs.Kind.ENTRIES))
        assertEquals(canonA, canonB)
    }

    @Test
    fun userEditAfterAdoptDirtiesLaneOnlyOnce() = runBlocking {
        // Adopts clean (no dirty), a real user edit re-stamps ts, and only that pushes.
        val a = Fixture(listOf(filter(1, "u-1", title = "Alpha", order = 0, ts = 400)))
        val modelA = a.lane.localModel()!!
        val b = Fixture(listOf(filter(9, "u-1", title = "Alpha", order = 0, ts = 400)))
        b.lane.applyMerged(modelA)
        val clean = CanonicalJson.encode(
            LaneBlobs.canonicalize(b.lane.localModel()!!, LaneBlobs.Kind.ENTRIES),
        )
        val server = CanonicalJson.encode(LaneBlobs.canonicalize(modelA, LaneBlobs.Kind.ENTRIES))
        assertEquals(server, clean)

        // user renames via a write-site that stamps ts (the only sanctioned dirty path)
        val row = b.dao.getByUuid("u-1")!!
        b.dao.update(row.copy(title = "Renamed by user", ts = 800))
        val dirty = CanonicalJson.encode(
            LaneBlobs.canonicalize(b.lane.localModel()!!, LaneBlobs.Kind.ENTRIES),
        )
        assertFalse(dirty == server)
    }
}
