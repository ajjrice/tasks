package org.tasks.caldav.settings

import at.bitfire.dav4jvm.Property
import io.ktor.http.Url
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.tasks.DatabaseTest
import org.tasks.InMemoryDataStore
import org.tasks.caldav.CaldavClient
import org.tasks.data.NO_ORDER
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.Filter
import org.tasks.filters.mapToSerializedString
import org.tasks.preferences.TasksPreferences

/**
 * M1d wiring: coordinator gating (designation, inertness when unhosted), the rate-limit clock,
 * manual bypass, and end-to-end push/pull through the real engine + real FilterSettingsLane +
 * real Room daos, against a mocked [CaldavClient] backed by an in-memory property map.
 *
 * Engine merge semantics themselves are [SettingsLaneEngineTest]'s and lane semantics
 * [FilterSettingsLaneTest]'s — this test owns only the seam between them and the sync pass.
 */
class SettingsSyncCoordinatorTest : DatabaseTest() {

    private val prefs = TasksPreferences(InMemoryDataStore())
    private val caldavDao by lazy { db.caldavDao() }
    private val filterDao by lazy { db.filterDao() }
    private val syncLog = SettingsSyncLog()
    private val designations = LaneDesignations(prefs)
    private val stateStore = DataStoreLaneStateStore(prefs)
    private val tombstones = FilterTombstones(prefs)
    private val refreshes = mutableListOf<Int>()
    private val broadcaster = object : org.tasks.broadcast.RefreshBroadcaster {
        override fun broadcastRefresh() = Unit.also { refreshes.add(1) }
    }
    private val coordinator by lazy {
        SettingsSyncCoordinator(prefs, caldavDao, filterDao, tombstones, syncLog, designations, stateStore, broadcaster)
    }

    private val url = Url("http://localhost/alex/")
    private val payload = LaneWire.payloadProp(LaneWire.FILTER_SETTINGS)
    private val twin = LaneWire.twinProp(LaneWire.FILTER_SETTINGS)

    private class FakeServer {
        val props = mutableMapOf<Property.Name, String>()
        var patchCount = 0
        var readCount = 0
    }

    private fun clientFor(server: FakeServer): CaldavClient = mock {
        onBlocking { principal() } doReturn url
        onBlocking { laneProperties(any(), any()) } doAnswer { inv ->
            server.readCount++
            val names: List<Property.Name> = inv.getArgument(1)
            names.associateWith { server.props[it] }
        }
        onBlocking { pushLaneSet(any(), any()) } doAnswer { inv ->
            server.patchCount++
            val set: List<Pair<Property.Name, String>> = inv.getArgument(1)
            set.forEach { (name, value) -> server.props[name] = value }
            true
        }
    }

    private suspend fun account(): CaldavAccount {
        val inserted = caldavDao.insert(
            CaldavAccount(uuid = "acct-A", url = "http://localhost/dav", username = "u", password = "p")
        )
        return CaldavAccount(
            id = inserted,
            uuid = "acct-A",
            url = "http://localhost/dav",
            username = "u",
            password = "p",
        )
    }

    private suspend fun insertCalendar(uuid: String, account: String) {
        caldavDao.insert(
            CaldavCalendar(account = account, uuid = uuid, name = "Cal $uuid", url = "http://localhost/dav/$uuid/")
        )
    }

    private suspend fun insertFilter(id: Long, uuid: String?, title: String, ts: Long = 1_000L) {
        filterDao.insert(
            Filter(
                id = id,
                title = title,
                sql = null,
                values = mapToSerializedString(mapOf("caldav" to "cal-1")),
                criterion = "caldavlist|cal-1|Calendar|0|",
                color = 0,
                icon = null,
                order = NO_ORDER,
                uuid = uuid,
                ts = ts,
            )
        )
    }

    @Test
    fun unhostedLaneIsInert() = runBlocking {
        val server = FakeServer()
        coordinator.syncLanes(account(), clientFor(server), manual = true)
        assertEquals(0, server.readCount)
        assertEquals(0, server.patchCount)
        assertTrue(syncLog.snapshot().isEmpty())
    }

    @Test
    fun designatedHostPushesLocalStateOnFirstPass() = runBlocking {
        val account = account()
        insertCalendar("cal-1", "acct-A")
        insertFilter(0, "f-1", "Work")
        designations.setStoreAccountId(LaneWire.FILTER_SETTINGS, account.id)
        val server = FakeServer()

        coordinator.syncLanes(account, clientFor(server), manual = true)

        assertTrue("payload landed on server", server.props.containsKey(payload))
        assertTrue("version twin landed on server", server.props.containsKey(twin))
        assertEquals(1, server.patchCount)
        assertTrue(
            syncLog.snapshot().any { it.level == SettingsSyncLog.Level.INFO && it.text.startsWith("pushed") },
        )
        assertTrue("push alone changes nothing locally: no refresh", refreshes.isEmpty())
    }

    @Test
    fun automaticFollowUpPassIsRateLimited() = runBlocking {
        val account = account()
        insertCalendar("cal-1", "acct-A")
        insertFilter(0, "f-1", "Work")
        designations.setStoreAccountId(LaneWire.FILTER_SETTINGS, account.id)
        val server = FakeServer()

        coordinator.syncLanes(account, clientFor(server), manual = true)
        val reads = server.readCount
        val lines = syncLog.snapshot().size

        coordinator.syncLanes(account, clientFor(server), manual = false)

        assertEquals("rate-limited pass must not touch the network", reads, server.readCount)
        assertEquals("rate-limited pass logs nothing", lines, syncLog.snapshot().size)
    }

    @Test
    fun manualPassBypassesRateLimitAndStaysCleanAfterPush() = runBlocking {
        val account = account()
        insertCalendar("cal-1", "acct-A")
        insertFilter(0, "f-1", "Work")
        designations.setStoreAccountId(LaneWire.FILTER_SETTINGS, account.id)
        val server = FakeServer()

        coordinator.syncLanes(account, clientFor(server), manual = true)
        coordinator.syncLanes(account, clientFor(server), manual = true)

        assertEquals("adoption is clean: still exactly one patch", 1, server.patchCount)
        assertTrue(
            syncLog.snapshot().any { it.text.startsWith("no_server_change") },
        )
    }

    @Test
    fun pullAppliesRemoteFilterToLocalDatabase() = runBlocking {
        val account = account()
        insertCalendar("cal-9", "acct-A")
        designations.setStoreAccountId(LaneWire.FILTER_SETTINGS, account.id)
        val server = FakeServer()
        val remoteModel = buildJsonObject {
            put("version", 1)
            put("ts", 500)
            put(
                "entries",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("uuid", "remote-1")
                            put("ts", 500)
                            put("title", "Remote")
                            put("criterion", "caldavlist|cal-9|Calendar|0|")
                            put(
                                "values",
                                buildJsonObject {
                                    put(
                                        "caldav",
                                        buildJsonObject {
                                            put("ref", "list")
                                            put("acct", "acct-A")
                                            put("uuid", "cal-9")
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
            // realistic publishing shape: FilterSettingsLane always publishes the order array
            put("order", buildJsonArray { add(JsonPrimitive("remote-1")) })
            put("rev", "srv-1")
        }
        server.props[payload] = JsonObject(remoteModel.toMap()).toString()
        server.props[twin] = "srv-1"

        coordinator.syncLanes(account, clientFor(server), manual = true)

        val filters = filterDao.getFilters()
        assertEquals(1, filters.size)
        assertEquals("Remote", filters.first().title)
        assertEquals("remote-1", filters.first().uuid)
        assertEquals(500L, filters.first().ts)
        assertEquals("adoption must not echo a patch", 0, server.patchCount)
        assertTrue("applied server content must re-read open panes", refreshes.isNotEmpty())
    }

    @Test
    fun laneFailureIsLoggedNotThrown() = runBlocking {
        val account = account()
        insertCalendar("cal-1", "acct-A")
        insertFilter(0, "f-1", "Work")
        designations.setStoreAccountId(LaneWire.FILTER_SETTINGS, account.id)
        val failing = mock<CaldavClient> {
            onBlocking { principal() } doReturn url
            onBlocking { laneProperties(any(), any()) } doAnswer { throw IllegalStateException("boom") }
        }
        coordinator.syncLanes(account, failing, manual = true)
        assertTrue(
            syncLog.snapshot().any { it.level == SettingsSyncLog.Level.ERROR && it.text.contains("boom") },
        )
    }
}
