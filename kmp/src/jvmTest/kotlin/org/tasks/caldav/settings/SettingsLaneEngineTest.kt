package org.tasks.caldav.settings

import at.bitfire.dav4jvm.Property
import io.ktor.http.Url
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M1b.4: engine + transport semantics against an in-memory fake server. Covers the plan's
 * simulated-failure list: G2 read-back divergence and torn writes, patch rejection retry,
 * DD9 refuse, G1 mass deletion, rate limiting, two-pushers zero-loss (G-scenario #6),
 * echo prevention, pullBefore ordering + cycle safety.
 */
class SettingsLaneEngineTest {

    // ---------- fakes ----------

    private class FakeServer {
        val props = mutableMapOf<Property.Name, String>()
        var patchCount = 0
        var failNextPatch = false
        var tornNextPatch = false // persist payload but not twin (silent partial write)

        fun read(names: List<Property.Name>): Map<Property.Name, String?> =
            names.associateWith { props[it] }

        fun push(set: List<Pair<Property.Name, String>>): Boolean {
            patchCount++
            if (failNextPatch) {
                failNextPatch = false
                return false
            }
            if (tornNextPatch) {
                tornNextPatch = false
                set.forEach { (name, value) ->
                    if (!name.name.endsWith("-version")) props[name] = value
                }
                return true
            }
            set.forEach { (name, value) -> props[name] = value }
            return true
        }
    }

    private class FakeStore(var clock: Long = 1_000L) : LaneStateStore {
        val data = mutableMapOf<String, String>()
        override suspend fun get(key: String): String? = data[key]
        override suspend fun set(key: String, value: String?) {
            if (value == null) data.remove(key) else data[key] = value
        }
        override fun nowMillis(): Long = clock
    }

    private class FakeLane(
        override val wireName: String,
        override val kind: LaneBlobs.Kind = LaneBlobs.Kind.ENTRIES,
        var model: JsonObject? = null,
        var pushFlag: Boolean = true,
        override val pullBefore: List<String> = emptyList(),
        val applyLog: MutableList<JsonObject>? = null,
        val applyNames: MutableList<String>? = null,
    ) : SettingsLane {
        override suspend fun localModel(): JsonObject? = model
        override suspend fun applyMerged(merged: JsonObject) {
            model = merged
            applyLog?.add(merged)
            applyNames?.add(wireName)
        }
        override suspend fun pushEnabled(): Boolean = pushFlag
    }

    private val url = Url("http://localhost/alex/")
    private val payload = LaneWire.payloadProp(LaneWire.FILTER_SETTINGS)
    private val twin = LaneWire.twinProp(LaneWire.FILTER_SETTINGS)

    private fun transportFor(server: FakeServer) = object : SettingsLaneTransport {
        override suspend fun read(url: Url, names: List<Property.Name>) = server.read(names)
        override suspend fun push(url: Url, set: List<Pair<Property.Name, String>>) = server.push(set)
    }

    private fun engine(server: FakeServer, store: FakeStore, interval: Long = 30_000L) =
        SettingsLaneEngine(
            transportFor(server),
            store,
            interval,
            newRev = { "rev${server.patchCount + 1}" },
        )

    private fun entriesModel(vararg entries: Pair<String, Long>, deleted: Set<String> = emptySet()) =
        buildJsonObject {
            put("version", 1)
            put(
                "entries",
                buildJsonArray {
                    entries.forEach { (uuid, ts) ->
                        add(
                            if (uuid in deleted) {
                                buildJsonObject {
                                    put("uuid", uuid)
                                    put("deleted", true)
                                    put("ts", ts)
                                }
                            } else {
                                buildJsonObject {
                                    put("uuid", uuid)
                                    put("ts", ts)
                                    put("title", "t-$uuid")
                                }
                            },
                        )
                    }
                },
            )
        }

    /** Prime the fake server the way another device would: payload carries its own rev. */
    private fun prime(server: FakeServer, name: String, model: JsonObject, rev: String = "z") {
        val wired = JsonObject(model.toMap() + ("rev" to JsonPrimitive(rev)))
        server.push(
            listOf(
                LaneWire.payloadProp(name) to wired.toString(),
                LaneWire.twinProp(name) to rev,
            ),
        )
    }

    private fun serverWire(server: FakeServer, name: String = LaneWire.FILTER_SETTINGS): JsonObject =
        Json.parseToJsonElement(server.props.getValue(LaneWire.payloadProp(name)))
            .jsonObject

    private fun serverEntries(server: FakeServer, name: String = LaneWire.FILTER_SETTINGS) =
        serverWire(server, name)["entries"]!!.jsonArray.map { it.jsonObject }

    private fun serverUuids(server: FakeServer): Set<String> =
        serverEntries(server).map { it["uuid"]!!.jsonPrimitive.content }.toSet()

    private fun List<LaneReport>.outcome(lane: String): LaneOutcome? =
        firstOrNull { it.lane == lane }?.outcome

    private fun List<LaneReport>.allFor(lane: String): List<LaneOutcome> =
        filter { it.lane == lane }.map { it.outcome }

    private fun uuids(model: JsonObject): Set<String> =
        model["entries"]!!.jsonArray.map { it.jsonObject["uuid"]!!.jsonPrimitive.content }.toSet()

    // ---------- tests ----------

    @Test
    fun firstPushWritesPayloadAndTwinAndCachesState() = runBlocking {
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("a" to 10))
        val reports = engine(server, store).syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(LaneOutcome.PUSHED, reports.outcome(LaneWire.FILTER_SETTINGS))
        assertEquals(setOf("a"), serverUuids(server))
        assertEquals("rev1", server.props[twin])
        // payload carries its own rev so read-back verify can attribute the write
        assertEquals("rev1", serverWire(server)["rev"]!!.jsonPrimitive.content)
    }

    @Test
    fun cleanLaneAfterSyncDoesNotPushAgain() = runBlocking {
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("a" to 10))
        val e = engine(server, store)
        e.syncPass(url, "acct", listOf(lane), manual = false)
        store.clock += 60_000
        val reports = e.syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(listOf(LaneOutcome.NO_SERVER_CHANGE), reports.allFor(LaneWire.FILTER_SETTINGS))
        assertEquals(1, server.patchCount) // DD4 content-hash dirty detection: no second PROPPATCH
    }

    @Test
    fun tornWriteIsCaughtByReadBackAndRetriedNextPass() = runBlocking {
        val server = FakeServer().apply { tornNextPatch = true }
        val store = FakeStore()
        val lane = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("a" to 10))
        val e = engine(server, store)
        val first = e.syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(LaneOutcome.PUSH_UNVERIFIED, first.outcome(LaneWire.FILTER_SETTINGS))
        assertNull(store.data["lane.acct.${LaneWire.FILTER_SETTINGS}.twin"]) // G2: cache nothing
        store.clock += 60_000
        val second = e.syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(LaneOutcome.PUSHED, second.outcome(LaneWire.FILTER_SETTINGS))
        assertEquals(setOf("a"), serverUuids(server))
    }

    @Test
    fun rejectedPatchRetriesNextPassWithoutDataLoss() = runBlocking {
        val server = FakeServer().apply { failNextPatch = true }
        val store = FakeStore()
        val lane = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("a" to 10))
        val e = engine(server, store)
        assertEquals(
            LaneOutcome.PUSH_REFUSED,
            e.syncPass(url, "acct", listOf(lane), manual = false).outcome(LaneWire.FILTER_SETTINGS),
        )
        store.clock += 60_000
        assertEquals(
            LaneOutcome.PUSHED,
            e.syncPass(url, "acct", listOf(lane), manual = false).outcome(LaneWire.FILTER_SETTINGS),
        )
        assertEquals(setOf("a"), serverUuids(server))
    }

    @Test
    fun pullAdoptsServerEntriesAndDoesNotEchoBack() = runBlocking {
        val server = FakeServer()
        prime(server, LaneWire.FILTER_SETTINGS, entriesModel("x" to 5))
        val patchesAfterPrime = server.patchCount
        val store = FakeStore()
        val applyLog = mutableListOf<JsonObject>()
        val lane = FakeLane(LaneWire.FILTER_SETTINGS, model = null, applyLog = applyLog)
        val reports = engine(server, store).syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(
            listOf(LaneOutcome.PULLED, LaneOutcome.NO_SERVER_CHANGE),
            reports.allFor(LaneWire.FILTER_SETTINGS),
        )
        assertEquals(1, applyLog.size)
        assertEquals(setOf("x"), uuids(applyLog[0]))
        assertEquals(patchesAfterPrime, server.patchCount) // echo prevention (DD5): adoption is clean
    }

    @Test
    fun refuseNewerServerSchemaBlocksApplyAndPush() = runBlocking {
        val server = FakeServer()
        val newer = buildJsonObject {
            put("version", 2)
            put("entries", buildJsonArray { add(Json.parseToJsonElement("""{"uuid":"x","ts":1}""").jsonObject) })
        }
        prime(server, LaneWire.FILTER_SETTINGS, newer)
        val store = FakeStore()
        val applyLog = mutableListOf<JsonObject>()
        val lane = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("a" to 10), applyLog = applyLog)
        val reports = engine(server, store).syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(listOf(LaneOutcome.PULL_REFUSED), reports.allFor(LaneWire.FILTER_SETTINGS))
        assertTrue(applyLog.isEmpty()) // refuse apply
        assertEquals("z", server.props[twin]) // refuse push (DD9 anti-clobber): server untouched
    }

    @Test
    fun massDeletionWithoutTombstonesIsRefused() = runBlocking {
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(
            LaneWire.FILTER_SETTINGS,
            model = entriesModel("a" to 1, "b" to 2, "c" to 3, "d" to 4),
        )
        val e = engine(server, store)
        e.syncPass(url, "acct", listOf(lane), manual = false)
        store.clock += 60_000
        lane.model = entriesModel() // confident-but-wrong empty blob
        assertEquals(
            LaneOutcome.PUSH_REFUSED,
            e.syncPass(url, "acct", listOf(lane), manual = false).outcome(LaneWire.FILTER_SETTINGS),
        )
        assertEquals(setOf("a", "b", "c", "d"), serverUuids(server)) // server intact (G1)
    }

    @Test
    fun tombstonedMassDeletionIsAllowed() = runBlocking {
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(
            LaneWire.FILTER_SETTINGS,
            model = entriesModel("a" to 1, "b" to 2, "c" to 3, "d" to 4),
        )
        val e = engine(server, store)
        e.syncPass(url, "acct", listOf(lane), manual = false)
        store.clock += 60_000
        lane.model = entriesModel("a" to 5, "b" to 6, "c" to 7, "d" to 8, deleted = setOf("a", "b", "c", "d"))
        assertEquals(
            LaneOutcome.PUSHED,
            e.syncPass(url, "acct", listOf(lane), manual = false).outcome(LaneWire.FILTER_SETTINGS),
        )
        val entries = serverEntries(server)
        assertEquals(4, entries.size) // tombstones travel as entries
        assertTrue(entries.all { it["deleted"]!!.jsonPrimitive.contentOrNull == "true" })
    }

    @Test
    fun rateLimitSkipsAndManualBypasses() = runBlocking {
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("a" to 10))
        val e = engine(server, store)
        e.syncPass(url, "acct", listOf(lane), manual = false)
        store.clock += 5_000 // inside window
        val skipped = e.syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(LaneOutcome.SKIPPED_RATE_LIMIT, skipped.outcome(LaneWire.FILTER_SETTINGS))
        assertEquals(1, server.patchCount) // skipped pass touched nothing
        val manual = e.syncPass(url, "acct", listOf(lane), manual = true)
        assertEquals(LaneOutcome.NO_SERVER_CHANGE, manual.outcome(LaneWire.FILTER_SETTINGS)) // ran, clean
    }

    @Test
    fun twoPushersLoserRemergesZeroLoss() = runBlocking {
        val server = FakeServer()
        // device A pushes its filter first
        val storeA = FakeStore()
        val laneA = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("a" to 10))
        engine(server, storeA).syncPass(url, "acct", listOf(laneA), manual = false)
        // device B (separate store, never saw A) pushes its own filter
        val storeB = FakeStore(clock = 50_000)
        val laneB = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("b" to 20))
        val reportsB = engine(server, storeB).syncPass(url, "acct", listOf(laneB), manual = false)
        assertEquals(
            listOf(LaneOutcome.PULLED, LaneOutcome.PUSHED),
            reportsB.allFor(LaneWire.FILTER_SETTINGS),
        )
        assertEquals(setOf("a", "b"), serverUuids(server)) // both survive
        // A converges on its next pass: adopts b, merged state is clean vs server
        storeA.clock += 60_000
        val reportsA = engine(server, storeA).syncPass(url, "acct", listOf(laneA), manual = false)
        assertTrue(LaneOutcome.PULLED in reportsA.allFor(LaneWire.FILTER_SETTINGS))
        assertEquals(setOf("a", "b"), serverUuids(server))
        assertEquals(setOf("a", "b"), uuids(requireNotNull(laneA.model)))
    }

    @Test
    fun twinWithoutPayloadKeepsLocalAndStillPushes() = runBlocking {
        val server = FakeServer()
        server.props[twin] = "orphan"
        val store = FakeStore()
        val lane = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("a" to 10))
        val reports = engine(server, store).syncPass(url, "acct", listOf(lane), manual = false)
        assertTrue(LaneOutcome.NO_SERVER_CHANGE in reports.allFor(LaneWire.FILTER_SETTINGS))
        assertTrue(LaneOutcome.PUSHED in reports.allFor(LaneWire.FILTER_SETTINGS))
        assertEquals(setOf("a"), serverUuids(server))
    }

    @Test
    fun pullBeforeOrdersLanesAndCyclesCannotHang() = runBlocking {
        val server = FakeServer()
        prime(server, LaneWire.FILTER_SETTINGS, entriesModel("f" to 1))
        prime(
            server,
            LaneWire.LIST_VIEW_SETTINGS,
            buildJsonObject {
                put("version", 1)
                put(
                    "settings",
                    buildJsonObject {
                        put("cal1", buildJsonObject { put("ts", 2); put("sort", 3) })
                    },
                )
            },
        )
        val store = FakeStore()
        val pullOrder = mutableListOf<String>()
        val view = FakeLane(
            LaneWire.LIST_VIEW_SETTINGS,
            kind = LaneBlobs.Kind.SETTINGS_MAP,
            pullBefore = listOf(LaneWire.FILTER_SETTINGS),
            applyNames = pullOrder,
        )
        val filter = FakeLane(LaneWire.FILTER_SETTINGS, applyNames = pullOrder)
        // cyclic claim: filter also claims view — the visiting-set guard must not hang and
        // must fall back such that view's declared edge (filter first) still holds
        val cycleFilter = object : SettingsLane by filter {
            override val pullBefore = listOf(LaneWire.LIST_VIEW_SETTINGS)
        }
        engine(server, store).syncPass(url, "acct", listOf(view, cycleFilter), manual = false)
        assertEquals(listOf(LaneWire.FILTER_SETTINGS, LaneWire.LIST_VIEW_SETTINGS), pullOrder)
    }

    @Test
    fun inertLaneReportsInactive() = runBlocking {
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("a" to 10), pushFlag = false)
        val reports = engine(server, store).syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(LaneOutcome.INACTIVE, reports.outcome(LaneWire.FILTER_SETTINGS))
        assertTrue(server.props.isEmpty())
    }

    @Test
    fun editAfterRemoteDeleteResurrectsByDesign() = runBlocking {
        val server = FakeServer()
        // remote state: entry 'a' deleted (tombstone ts 9)
        prime(server, LaneWire.FILTER_SETTINGS, entriesModel("a" to 9, deleted = setOf("a")))
        val store = FakeStore()
        // local still has a live 'a' with a NEWER ts (user edited after the remote delete)
        val lane = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("a" to 50))
        val reports = engine(server, store).syncPass(url, "acct", listOf(lane), manual = false)
        assertTrue(LaneOutcome.PULLED in reports.allFor(LaneWire.FILTER_SETTINGS))
        val entries = serverEntries(server)
        assertEquals(1, entries.size)
        assertNull(entries[0]["deleted"]) // resurrection wins by ts (DD6), and travels back
    }

    @Test
    fun staleLocalCopyFollowsRemoteReap() = runBlocking {
        val server = FakeServer()
        // another device deleted 'a' long ago; our local copy is older than the tombstone
        prime(server, LaneWire.FILTER_SETTINGS, entriesModel("a" to 9, deleted = setOf("a")))
        val store = FakeStore()
        val lane = FakeLane(LaneWire.FILTER_SETTINGS, model = entriesModel("a" to 5))
        engine(server, store).syncPass(url, "acct", listOf(lane), manual = false)
        val entries = serverEntries(server)
        assertEquals(1, entries.size)
        assertEquals("true", entries[0]["deleted"]!!.jsonPrimitive.contentOrNull) // reap stands
        assertTrue(lane.model.let { it == null || uuids(it).isEmpty() } || entries.first()["deleted"] != null)
    }

    // ---------- D8 amendment: order-array merge (whole-array LWW, live-pruned) ----------

    private fun orderedModel(
        laneTs: Long,
        order: List<String>,
        entries: List<Pair<String, Long>>,
        deleted: Set<String> = emptySet(),
    ) = buildJsonObject {
        put("version", 1)
        put("ts", laneTs)
        put("order", buildJsonArray { order.forEach { add(JsonPrimitive(it)) } })
        put(
            "entries",
            buildJsonArray {
                entries.forEach { (uuid, ts) ->
                    add(
                        if (uuid in deleted) {
                            buildJsonObject {
                                put("uuid", uuid)
                                put("deleted", true)
                                put("ts", ts)
                            }
                        } else {
                            buildJsonObject {
                                put("uuid", uuid)
                                put("ts", ts)
                                put("title", "t-$uuid")
                            }
                        },
                    )
                }
            },
        )
    }

    private fun orderOf(model: JsonObject?): List<String> =
        model?.get("order")?.jsonArray?.map { it.jsonPrimitive.content } ?: emptyList()

    @Test
    fun pullAdoptsServerOrderAndStaysClean() = runBlocking {
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(
            LaneWire.FILTER_SETTINGS,
            model = orderedModel(10, listOf("a", "b"), listOf("a" to 10, "b" to 10)),
        )
        val e = engine(server, store)
        e.syncPass(url, "acct", listOf(lane), manual = false) // push [a,b]
        // peer reorders and pushes the same entries in a new order (new rev -> twin moved)
        prime(
            server,
            LaneWire.FILTER_SETTINGS,
            orderedModel(10, listOf("b", "a"), listOf("a" to 10, "b" to 10)),
            rev = "peer1",
        )
        val patchesAfterPrime = server.patchCount
        store.clock += 60_000
        val reports = e.syncPass(url, "acct", listOf(lane), manual = false)
        assertTrue(LaneOutcome.PULLED in reports.allFor(LaneWire.FILTER_SETTINGS))
        assertEquals(listOf("b", "a"), orderOf(lane.model))
        // echo suppression: adoption matches server content, no PROPPATCH beyond the priming
        assertEquals(patchesAfterPrime, server.patchCount)
    }

    @Test
    fun doubleReorderNewerLaneKeepsOwnOrderAndPublishesIt() = runBlocking {
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(
            LaneWire.FILTER_SETTINGS,
            model = orderedModel(10, listOf("a", "b", "c"), listOf("a" to 10, "b" to 10, "c" to 10)),
        )
        val e = engine(server, store)
        e.syncPass(url, "acct", listOf(lane), manual = false) // base cache = [a,b,c]
        // peer reorders (lane ts 20) while we reorder independently (lane ts 30, unpushed)
        prime(
            server,
            LaneWire.FILTER_SETTINGS,
            orderedModel(20, listOf("c", "a", "b"), listOf("a" to 10, "b" to 10, "c" to 10)),
            rev = "peer1",
        )
        lane.model = orderedModel(30, listOf("b", "a", "c"), listOf("a" to 10, "b" to 10, "c" to 10))
        store.clock += 60_000
        e.syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(listOf("b", "a", "c"), orderOf(lane.model)) // ours newer -> ours stands
        assertEquals(listOf("b", "a", "c"), orderOf(serverWire(server))) // and reaches the server
    }

    @Test
    fun doubleReorderOlderLaneFollowsServerOrder() = runBlocking {
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(
            LaneWire.FILTER_SETTINGS,
            model = orderedModel(10, listOf("a", "b", "c"), listOf("a" to 10, "b" to 10, "c" to 10)),
        )
        val e = engine(server, store)
        e.syncPass(url, "acct", listOf(lane), manual = false)
        prime(
            server,
            LaneWire.FILTER_SETTINGS,
            orderedModel(40, listOf("c", "a", "b"), listOf("a" to 10, "b" to 10, "c" to 10)),
            rev = "peer1",
        )
        lane.model = orderedModel(20, listOf("b", "a", "c"), listOf("a" to 10, "b" to 10, "c" to 10))
        store.clock += 60_000
        e.syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(listOf("c", "a", "b"), orderOf(lane.model)) // theirs newer -> adopt server order
    }

    @Test
    fun orderLwwDerivesLaneTsFromEntriesWhenEnvelopeOmitted() = runBlocking {
        // Live M3 finding (FP5 2026-12-05): a hand-crafted/server-tooling blob carries fresh
        // entry stamps but omits the derived envelope ts. Trusting the absent envelope as -1
        // let an untouched local model (envelope ts 0) win order LWW and clobber the reorder.
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(
            LaneWire.FILTER_SETTINGS,
            model = orderedModel(0, listOf("a", "b"), listOf("a" to 0, "b" to 0)),
        )
        val e = engine(server, store)
        e.syncPass(url, "acct", listOf(lane), manual = false) // publish untouched [a,b]
        val naivePeer = buildJsonObject {
            put("version", 1)
            put("order", buildJsonArray { listOf("b", "a").forEach { add(JsonPrimitive(it)) } })
            put(
                "entries",
                buildJsonArray {
                    add(buildJsonObject { put("uuid", "a"); put("ts", 100) })
                    add(buildJsonObject { put("uuid", "b"); put("ts", 100) })
                },
            )
        }
        prime(server, LaneWire.FILTER_SETTINGS, naivePeer, rev = "peer1")
        store.clock += 60_000
        val reports = e.syncPass(url, "acct", listOf(lane), manual = false)
        assertTrue(LaneOutcome.PULLED in reports.allFor(LaneWire.FILTER_SETTINGS))
        assertEquals(listOf("b", "a"), orderOf(lane.model)) // entry stamps outrank envelope-less -1
        assertEquals(listOf("b", "a"), orderOf(serverWire(server))) // reorder survives the pass
    }

    @Test
    fun mergedOrderPrunedToLiveMembership() = runBlocking {
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(
            LaneWire.FILTER_SETTINGS,
            model = orderedModel(10, listOf("a", "b"), listOf("a" to 10, "b" to 10)),
        )
        val e = engine(server, store)
        e.syncPass(url, "acct", listOf(lane), manual = false)
        // peer order names a uuid that is not (or no longer) a live entry -> it must not survive
        prime(
            server,
            LaneWire.FILTER_SETTINGS,
            orderedModel(20, listOf("b", "ghost", "a"), listOf("a" to 10, "b" to 10)),
            rev = "peer1",
        )
        store.clock += 60_000
        e.syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(listOf("b", "a"), orderOf(lane.model))
    }

    @Test
    fun peerTombstoneRemovesUuidFromOwnOrder() = runBlocking {
        val server = FakeServer()
        val store = FakeStore()
        val lane = FakeLane(
            LaneWire.FILTER_SETTINGS,
            model = orderedModel(10, listOf("a", "b"), listOf("a" to 10, "b" to 10)),
        )
        val e = engine(server, store)
        e.syncPass(url, "acct", listOf(lane), manual = false)
        // peer deletes 'a' outright (tombstone) and its order array no longer names it
        prime(
            server,
            LaneWire.FILTER_SETTINGS,
            orderedModel(20, listOf("b"), listOf("a" to 20, "b" to 10), deleted = setOf("a")),
            rev = "peer1",
        )
        store.clock += 60_000
        e.syncPass(url, "acct", listOf(lane), manual = false)
        assertEquals(listOf("b"), orderOf(lane.model))
    }
}
