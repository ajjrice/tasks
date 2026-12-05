package org.tasks.caldav.settings

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.tasks.data.NO_ORDER
import org.tasks.data.dao.CaldavDao
import org.tasks.data.entity.CaldavCalendar

/**
 * M3b: list-ordering lane semantics — mirror model shape, echo-clean round trip (DD5),
 * inert unknown ids (zero-loss), position/ts application, and the push readiness gate on
 * incomplete D9 handshakes.
 */
class ListOrderingLaneTest {

    private val accountUuid = "acct-A"
    private val syncLog = SettingsSyncLog()

    private class DaoStub(rows: List<CaldavCalendar>, unsynced: Int = 0) {
        val current = rows.toMutableList()
        val dao: CaldavDao = mock {
            onBlocking { getCalendarsByAccount(any()) } doAnswer { current.toList() }
            onBlocking { countUnsyncedCalendars(any()) } doReturn unsynced
            onBlocking { setOrder(any(), any(), any()) } doAnswer { inv ->
                val id: Long = inv.getArgument(0)
                val order: Int = inv.getArgument(1)
                val ts: Long = inv.getArgument(2)
                val index = current.indexOfFirst { row -> row.id == id }
                current[index] = current[index].copy(order = order).also { row -> row.ts = ts }
            }
        }
    }

    private fun calendar(
        syncUuid: String,
        name: String,
        id: Long,
        order: Int = NO_ORDER,
        ts: Long = 0L,
        synced: Boolean = true,
    ) = CaldavCalendar(
        id = id,
        account = accountUuid,
        uuid = "local-$id",
        name = name,
        order = order,
        syncUuid = syncUuid,
        synced = synced,
        ts = ts,
    )

    private fun lane(rows: List<CaldavCalendar>, unsynced: Int = 0): Pair<ListOrderingLane, DaoStub> {
        val stub = DaoStub(rows, unsynced)
        return ListOrderingLane(stub.dao, accountUuid, syncLog) to stub
    }

    // ---------- localModel ----------

    @Test
    fun `empty when no calendars carry adopted identity`() = runBlocking {
        val (lane, _) = lane(
            listOf(
                calendar("", "A", 1, synced = false),
                calendar("", "B", 2, synced = true), // synced flag but uuid never adopted
            ),
        )
        assertNull(lane.localModel())
    }

    @Test
    fun `model mirrors manual order then name for unordered rows`() = runBlocking {
        val (lane, _) = lane(
            listOf(
                calendar("u-bravo", "Bravo", 1, order = 0, ts = 10L),
                calendar("u-alpha", "Alpha", 2, order = 1, ts = 20L),
                calendar("u-charlie", "Charlie", 3, order = NO_ORDER, ts = 5L),
            ),
        )
        val model = lane.localModel()!!
        // NO_ORDER (-1) sorts ahead of manual positions — mirrors the filter lane tiebreak;
        // a first manual reorder renumbers every row, so mixed states are transient.
        assertEquals(listOf("list_u-charlie", "list_u-bravo", "list_u-alpha"), orderIds(model))
        assertEquals(20L, (model["ts"] as JsonPrimitive).long)
        val entries = (model["entries"] as JsonArray).map { it as JsonObject }
        assertEquals(3, entries.size)
        assertTrue(entries.all { (it["uuid"] as JsonPrimitive).content.startsWith("list_") })
        assertEquals(
            listOf(5L, 10L, 20L),
            entries.map { (it["ts"] as JsonPrimitive).long },
        )
    }

    // ---------- pushEnabled ----------

    @Test
    fun `push blocked while any calendar handshake incomplete`() = runBlocking {
        val (blocked, _) = lane(listOf(calendar("u-a", "A", 1)), unsynced = 1)
        assertTrue(!blocked.pushEnabled())
        val (ready, _) = lane(listOf(calendar("u-a", "A", 1)), unsynced = 0)
        assertTrue(ready.pushEnabled())
    }

    // ---------- applyMerged ----------

    @Test
    fun `applies positions and server stamps`() = runBlocking {
        val (lane, stub) = lane(
            listOf(
                calendar("u-alpha", "Alpha", 1, order = 0, ts = 7L),
                calendar("u-bravo", "Bravo", 2, order = 1, ts = 9L),
            ),
        )
        lane.applyMerged(
            blob(
                order = listOf("list_u-bravo", "list_u-alpha"),
                entries = listOf("list_u-bravo" to 100L, "list_u-alpha" to 101L),
            ),
        )
        val byName = stub.current.associateBy { it.name }
        assertEquals(0, byName.getValue("Bravo").order)
        assertEquals(100L, byName.getValue("Bravo").ts)
        assertEquals(1, byName.getValue("Alpha").order)
        assertEquals(101L, byName.getValue("Alpha").ts)
    }

    @Test
    fun `unknown ids stay inert — never rewritten, never refused`() = runBlocking {
        val (lane, stub) = lane(listOf(calendar("u-alpha", "Alpha", 1, order = 0, ts = 7L)))
        lane.applyMerged(
            blob(
                order = listOf("list_u-ghost", "list_u-alpha", "list_u-ghost2"),
                entries = listOf("list_u-ghost" to 50L, "list_u-alpha" to 60L, "list_u-ghost2" to 55L),
            ),
        )
        // ghosts consume no position (cdl_order is a local render cache; the relative
        // sequence of KNOWN rows is what travels) — alpha takes slot 0, no crash
        assertEquals(0, stub.current.single().order)
        assertEquals(60L, stub.current.single().ts)
    }

    @Test
    fun `entry missing from order array gets appended`() = runBlocking {
        val (lane, stub) = lane(
            listOf(
                calendar("u-alpha", "Alpha", 1, order = 0, ts = 1L),
                calendar("u-bravo", "Bravo", 2, order = 1, ts = 1L),
            ),
        )
        lane.applyMerged(
            blob(
                order = listOf("list_u-alpha"),
                entries = listOf("list_u-alpha" to 10L, "list_u-bravo" to 11L),
            ),
        )
        val byName = stub.current.associateBy { it.name }
        assertEquals(0, byName.getValue("Alpha").order)
        assertEquals(1, byName.getValue("Bravo").order)
    }

    // ---------- DD5 echo suppression ----------

    @Test
    fun `pure adoption re-derives byte-identical model`() = runBlocking {
        val (lane, _) = lane(
            listOf(
                calendar("u-alpha", "Alpha", 1, order = 5, ts = 3L),
                calendar("u-bravo", "Bravo", 2, order = 2, ts = 4L),
            ),
        )
        val server = blob(
            order = listOf("list_u-bravo", "list_u-alpha"),
            entries = listOf("list_u-bravo" to 4L, "list_u-alpha" to 3L),
        )
        lane.applyMerged(server)
        val canonicalServer = LaneBlobs.canonicalize(server, LaneBlobs.Kind.ENTRIES)
        val canonicalLocal = LaneBlobs.canonicalize(lane.localModel()!!, LaneBlobs.Kind.ENTRIES)
        assertEquals(LaneBlobs.hashOf(canonicalServer), LaneBlobs.hashOf(canonicalLocal))
    }

    // ---------- helpers ----------

    private fun blob(order: List<String>, entries: List<Pair<String, Long>>): JsonObject =
        buildJsonObject {
            put("version", 1)
            put("ts", entries.maxOf { it.second })
            put("order", buildJsonArray { order.forEach { add(JsonPrimitive(it)) } })
            put(
                "entries",
                buildJsonArray {
                    entries.forEach { (id, ts) ->
                        add(buildJsonObject { put("uuid", id); put("ts", ts) })
                    }
                },
            )
        }

    private fun orderIds(model: JsonObject): List<String> =
        (model["order"] as JsonArray).map { (it as JsonPrimitive).content }
}
