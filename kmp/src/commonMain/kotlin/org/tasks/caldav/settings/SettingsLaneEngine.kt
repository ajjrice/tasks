package org.tasks.caldav.settings

import at.bitfire.dav4jvm.Property
import io.ktor.http.Url
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.tasks.data.UUIDHelper
import org.tasks.time.DateTimeUtils2

/**
 * What one lane sync looks like from the outside (DD1): the lane supplies identity, kind, and the
 * local read/apply sides; the engine owns store handles, merge, guards, transport sequencing.
 * Lane implementations (filter-settings etc.) land in M1c/M1d; the engine is lane-agnostic and is
 * tested green against fakes in M1b.
 */
interface SettingsLane {
    /** Wire property name per SPEC D5 table ("filter-settings"). */
    val wireName: String
    val kind: LaneBlobs.Kind

    /** Highest blob schema this lane's applier understands (per-lane DD9; capped by
     * [LaneGuards.CURRENT_SCHEMA_VERSION]). */
    val supportedVersion: Int get() = LaneGuards.CURRENT_SCHEMA_VERSION

    /** Lanes whose pull must precede this lane's pull (D8 edges, e.g. filter-settings). */
    val pullBefore: List<String> get() = emptyList()

    /** Current local state as the lane model (same shape as the lane's canonical model),
     *  or null when there is nothing to store. */
    suspend fun localModel(): JsonObject?

    /** Apply the merged model locally. Implementations must be idempotent for equal input. */
    suspend fun applyMerged(merged: JsonObject)

    /** Engine skips push for lanes whose local model must not travel (rare; DD2 inert). */
    suspend fun pushEnabled(): Boolean = true
}

/** Thin transport seam so the engine tests with fakes (M1b.4); CaldavClient-backed in M1d. */
interface SettingsLaneTransport {
    /** ONE batched PROPFIND (M1b.1). Missing/404 names map to null (R4 §4d). */
    suspend fun read(url: Url, names: List<Property.Name>): Map<Property.Name, String?>

    /** ONE batched PROPPATCH (M1b.2); true = server accepted the patch envelope. */
    suspend fun push(url: Url, set: List<Pair<Property.Name, String>>): Boolean
}

/** Durable per-(account, lane) state: base mirror, snapshot hash, last-seen twin, last-sync clock.
 *  DataStore-backed in M1d; keys are fully qualified so lanes never collide. */
interface LaneStateStore {
    suspend fun get(key: String): String?
    suspend fun set(key: String, value: String?)
    fun nowMillis(): Long = DateTimeUtils2.currentTimeMillis()
}

data class LaneReport(val lane: String, val outcome: LaneOutcome, val detail: String? = null)

enum class LaneOutcome {
    NO_SERVER_CHANGE,
    PULLED,
    PULL_REFUSED,        // DD9 newer schema on server — apply AND push refused this pass
    PUSHED,
    PUSH_REFUSED,        // G1/G-size/schema guard tripped (reason in detail)
    PUSH_UNVERIFIED,     // G2: read-back mismatch — nothing cached, retried next pass
    SKIPPED_RATE_LIMIT,
    INACTIVE,            // lane inert (store moved/deleted, DD2)
}

/**
 * The lane loop (DD1/DD4/DD5/DD8, G1/G2 gates). One [syncPass] hitches the existing account sync:
 * batched twin read → pull-changed lanes in pullBefore order → dirty lanes push with read-back
 * verify. All state is content-hashed, so a crash anywhere before the next pass re-derives the
 * correct next action from (base, snap, twin) alone.
 */
class SettingsLaneEngine(
    private val transport: SettingsLaneTransport,
    private val store: LaneStateStore,
    private val minIntervalMillis: Long = DEFAULT_MIN_INTERVAL,
    private val newRev: () -> String = { UUIDHelper.newUUID() },
) {
    companion object {
        const val DEFAULT_MIN_INTERVAL = 30_000L // DD8 rate-limit pref default
        private const val REV_KEY = "rev"
    }

    suspend fun syncPass(
        url: Url,
        accountUuid: String,
        lanes: List<SettingsLane>,
        manual: Boolean,
    ): List<LaneReport> {
        val ordered = topoSort(lanes)
        val now = store.nowMillis()
        val reports = mutableListOf<LaneReport>()
        val active = ordered.filter { lane ->
            if (manual) return@filter true
            val last = store.get(key(accountUuid, lane.wireName, "last"))?.toLongOrNull()
            last == null || now - last >= minIntervalMillis
        }
        (ordered - active.toSet()).forEach {
            reports += LaneReport(it.wireName, LaneOutcome.SKIPPED_RATE_LIMIT)
        }
        if (active.isEmpty()) return reports

        // M1b.1: ONE PROPFIND for every twin in the pass
        val twins = transport.read(url, active.map { LaneWire.twinProp(it.wireName) })

        // ---- pull: only lanes whose twin moved (cheap change detection, tag-lane pattern) ----
        val changed = active.filter { lane ->
            twins[LaneWire.twinProp(lane.wireName)] != store.get(key(accountUuid, lane.wireName, "twin"))
        }
        val refusedPull = mutableSetOf<String>()
        if (changed.isNotEmpty()) {
            val payloads = transport.read(url, changed.map { LaneWire.payloadProp(it.wireName) })
            for (lane in changed) {
                val serverText = payloads[LaneWire.payloadProp(lane.wireName)]
                val twin = twins[LaneWire.twinProp(lane.wireName)]
                if (serverText == null) {
                    // twin exists but payload absent: partial server state or first twin-only write;
                    // treat as no data yet but remember the twin so we don't re-read every pass.
                    store.set(key(accountUuid, lane.wireName, "twin"), twin)
                    reports += LaneReport(lane.wireName, LaneOutcome.NO_SERVER_CHANGE, "twin without payload")
                    continue
                }
                when (val outcome = pull(accountUuid, lane, serverText, twin)) {
                    is PullResult.Refused -> {
                        refusedPull += lane.wireName
                        reports += LaneReport(lane.wireName, LaneOutcome.PULL_REFUSED, outcome.reason)
                    }
                    is PullResult.Ok -> reports += LaneReport(lane.wireName, LaneOutcome.PULLED, outcome.detail)
                }
            }
        }

        // ---- push: dirty lanes, guards, one PROPPATCH, G2 read-back ----
        for (lane in active) {
            if (lane.wireName in refusedPull) continue // DD9: refuse apply AND push
            if (!lane.pushEnabled()) {
                reports += LaneReport(lane.wireName, LaneOutcome.INACTIVE)
                continue
            }
            reports += push(accountUuid, lane, url)
        }
        active.forEach { store.set(key(accountUuid, it.wireName, "last"), store.nowMillis().toString()) }
        return reports
    }

    /** Pull result: Ok carries the sync-log detail, Refused the reason (DD9/guards). */
    private sealed interface PullResult {
        data class Ok(val detail: String) : PullResult
        data class Refused(val reason: String) : PullResult
    }

    private suspend fun pull(
        accountUuid: String,
        lane: SettingsLane,
        serverText: String,
        twin: String?,
    ): PullResult {
        val serverObj = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(serverText).jsonObject
        }.getOrElse { return PullResult.Refused("server payload is not valid JSON: ${it.message}") }
        when (val v = LaneGuards.checkSchema(serverObj)) {
            is LaneGuards.Verdict.Refuse -> return PullResult.Refused(v.reason)
            else -> if ((serverObj["version"] as? JsonPrimitive)?.intOrNull
                    ?.let { it > lane.supportedVersion } == true
            ) return PullResult.Refused("lane schema newer than lane applier supports (DD9)")
        }
        val theirsCanonical = LaneBlobs.canonicalize(serverObj, lane.kind)
        val baseText = store.get(key(accountUuid, lane.wireName, "base"))
        val baseCanonical = baseText?.let {
            runCatching {
                LaneBlobs.canonicalize(
                    kotlinx.serialization.json.Json.parseToJsonElement(it).jsonObject,
                    lane.kind,
                )
            }.getOrNull()
        }
        val ours = lane.localModel()?.let { LaneBlobs.canonicalize(it, lane.kind) }
        val baseMap = LaneEntries.extract(theirsBaseOrEmpty(baseCanonical), lane.kind)
        val theirsMap = LaneEntries.extract(theirsCanonical, lane.kind)
        val oursMap = LaneEntries.extract(ours ?: emptyObject, lane.kind)
        val merged = LaneMerge.mergeEntries(baseMap, theirsMap, oursMap)
        val mergedModel = LaneEntries.rebuild(
            merged.entries,
            lane.kind,
            ours ?: theirsCanonical,
            // D8 amendment: entry membership merged per-entry above; the order array is
            // whole-array LWW (interleaving two independent reorders produces mush).
            orderOverride = mergedOrder(baseCanonical, theirsCanonical, ours, merged),
        )
        lane.applyMerged(mergedModel)
        // Snapshot semantics (G-scenario #6 zero-loss): base mirror + dirty hash track the
        // SERVER content, never the merged result. If they tracked merged content, a conflict
        // loser would apply the merge locally, look clean, and its local-only entries would
        // never reach the server. Content equality vs the server blob is the push trigger;
        // echo prevention still holds because a pure adoption leaves local == server.
        store.set(key(accountUuid, lane.wireName, "base"), CanonicalJson.encode(theirsCanonical))
        store.set(key(accountUuid, lane.wireName, "snap"), LaneBlobs.hashOf(theirsCanonical))
        store.set(key(accountUuid, lane.wireName, "twin"), twin)
        return PullResult.Ok("merged ${merged.stats}")
    }

    private suspend fun push(accountUuid: String, lane: SettingsLane, url: Url): LaneReport {
        val local = lane.localModel()
            ?: return LaneReport(lane.wireName, LaneOutcome.NO_SERVER_CHANGE, "nothing local")
        val canonical = LaneBlobs.canonicalize(local, lane.kind)
        val canonicalText = CanonicalJson.encode(canonical)
        val bytes = canonicalText.encodeToByteArray()
        val snap = LaneBlobs.hashOf(canonical)
        if (snap == store.get(key(accountUuid, lane.wireName, "snap"))) {
            return LaneReport(lane.wireName, LaneOutcome.NO_SERVER_CHANGE, "clean") // DD4
        }
        when (val v = LaneGuards.checkSize(bytes)) {
            is LaneGuards.Verdict.Refuse -> return LaneReport(lane.wireName, LaneOutcome.PUSH_REFUSED, v.reason)
            else -> {}
        }
        when (val v = LaneGuards.checkSchema(canonical)) {
            is LaneGuards.Verdict.Refuse -> return LaneReport(lane.wireName, LaneOutcome.PUSH_REFUSED, v.reason)
            else -> {}
        }
        val baseCanonical = store.get(key(accountUuid, lane.wireName, "base"))?.let {
            runCatching {
                LaneBlobs.canonicalize(
                    kotlinx.serialization.json.Json.parseToJsonElement(it).jsonObject, lane.kind,
                )
            }.getOrNull()
        }
        when (
            val v = LaneGuards.checkMassDeletion(
                LaneEntries.extract(baseCanonical ?: emptyObject, lane.kind),
                LaneEntries.extract(canonical, lane.kind),
            )
        ) {
            is LaneGuards.Verdict.Refuse -> return LaneReport(lane.wireName, LaneOutcome.PUSH_REFUSED, v.reason)
            else -> {}
        }

        val rev = newRev()
        val wireText = CanonicalJson.encode(JsonObject(canonical + (REV_KEY to JsonPrimitive(rev))))
        val accepted = transport.push(
            url,
            listOf(
                LaneWire.payloadProp(lane.wireName) to wireText,
                LaneWire.twinProp(lane.wireName) to rev,
            ),
        )
        if (!accepted) {
            return LaneReport(lane.wireName, LaneOutcome.PUSH_REFUSED, "server rejected PROPPATCH")
        }

        // G2 read-back verify: re-read payload+twin, compare embedded rev and twin.
        val rb = transport.read(
            url,
            listOf(LaneWire.payloadProp(lane.wireName), LaneWire.twinProp(lane.wireName)),
        )
        val rbPayload = rb[LaneWire.payloadProp(lane.wireName)]
        val rbTwin = rb[LaneWire.twinProp(lane.wireName)]
        val rbRev = rbPayload?.let {
            runCatching {
                kotlinx.serialization.json.Json.parseToJsonElement(it).jsonObject[REV_KEY]
                    ?.jsonPrimitive?.content
            }.getOrNull()
        }
        if (rbRev != rev || rbTwin != rev) {
            // torn write / silent non-persistence / diverging server: retry next pass, cache nothing
            return LaneReport(
                lane.wireName, LaneOutcome.PUSH_UNVERIFIED,
                "read-back rev=$rbRev twin=$rbTwin expected=$rev",
            )
        }
        store.set(key(accountUuid, lane.wireName, "base"), canonicalText)
        store.set(key(accountUuid, lane.wireName, "snap"), snap)
        store.set(key(accountUuid, lane.wireName, "twin"), rev)
        return LaneReport(lane.wireName, LaneOutcome.PUSHED, "rev=$rev")
    }

    private fun theirsBaseOrEmpty(base: JsonObject?): JsonObject = base ?: emptyObject

    private fun topoSort(lanes: List<SettingsLane>): List<SettingsLane> {
        val byName = lanes.associateBy { it.wireName }
        val result = mutableListOf<SettingsLane>()
        val visiting = mutableSetOf<String>()
        val done = mutableSetOf<String>()
        fun visit(lane: SettingsLane) {
            if (lane.wireName in done || lane.wireName in visiting) return // cycle: declaration order
            visiting += lane.wireName
            lane.pullBefore.mapNotNull { byName[it] }.forEach(::visit)
            visiting -= lane.wireName
            done += lane.wireName
            result += lane
        }
        lanes.forEach(::visit)
        return result
    }

    private fun key(accountUuid: String, lane: String, field: String) =
        "lane.$accountUuid.$lane.$field"

    /**
     * D8 amendment — order-array merge for ENTRIES lanes: membership is merged per-entry by
     * [LaneMerge]; the order array itself is whole-array LWW (two independent reorders
     * interleaved are mush). Pruned to merged-live membership. Absent on one side = that side
     * has no opinion, the other side's array stands.
     */
    private fun mergedOrder(
        base: JsonObject?,
        theirs: JsonObject,
        ours: JsonObject?,
        merged: LaneMerge.Result,
    ): JsonArray? {
        val t = stringArray(theirs["order"])
        val o = ours?.let { stringArray(it["order"]) }
        if (t == null && o == null) return null
        val candidates: List<String> = when {
            t == null -> o!!
            o == null -> t
            else -> LaneMerge.mergeOrder(
                base?.let { stringArray(it["order"]) } ?: emptyList(),
                t,
                o,
                oursNewer = laneTs(ours) > laneTs(theirs),
            )
        }
        val live = merged.entries
            .filterValues { it is LaneMerge.EntryState.Present }
            .keys
        return JsonArray(candidates.filter { it in live }.map { JsonPrimitive(it) })
    }

    private fun stringArray(element: JsonElement?): List<String>? =
        (element as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

    /** Lane-level stamp = envelope ts, else max entry ts; nothing known = oldest.
     *  The envelope is derived from entry stamps at push time, so reading it back must derive
     *  identically when a writer omitted it (hand-crafted or tooling payloads): trusting an
     *  absent envelope as authoritative (-1) made a fresh-entry blob lose whole-array order
     *  LWW to an untouched local model (live M3 finding, FP5 2026-12-05). */
    private fun laneTs(canonical: JsonObject?): Long {
        if (canonical == null) return -1L
        (canonical[LaneBlobs.TS_KEY] as? JsonPrimitive)?.longOrNull?.let { return it }
        var max = -1L
        (canonical["entries"] as? JsonArray)?.forEach { element ->
            val ts = (element as? JsonObject)?.get(LaneBlobs.TS_KEY)
                ?.let { (it as? JsonPrimitive)?.longOrNull } ?: 0L
            if (ts > max) max = ts
        }
        return max
    }

    private val emptyObject = JsonObject(emptyMap())
}

/** Model <-> per-entry maps bridge for [LaneMerge] (ENTRIES + SETTINGS_MAP kinds). */
object LaneEntries {

    fun extract(canonical: JsonObject, kind: LaneBlobs.Kind): Map<String, LaneMerge.EntryState> =
        when (kind) {
            LaneBlobs.Kind.ENTRIES ->
                (canonical["entries"] as? JsonArray ?: JsonArray(emptyList()))
                    .map { it.jsonObject }
                    .associate { e ->
                        val uuid = e["uuid"]?.jsonPrimitive?.content ?: error("lane entry without uuid")
                        uuid to stateOf(e)
                    }
            LaneBlobs.Kind.SETTINGS_MAP ->
                (canonical["settings"] as? JsonObject ?: JsonObject(emptyMap()))
                    .entries.associate { (k, v) -> k to stateOf(v.jsonObject) }
            LaneBlobs.Kind.SEQUENCE ->
                throw UnsupportedOperationException(
                    "sequence-lane merge is M2 scope (list-ordering); engine refuses these lanes in M1",
                )
        }

    fun rebuild(
        merged: Map<String, LaneMerge.EntryState>,
        kind: LaneBlobs.Kind,
        envelope: JsonObject,
        orderOverride: JsonArray? = null,
    ): JsonObject {
        val version = envelope["version"] ?: JsonPrimitive(LaneGuards.CURRENT_SCHEMA_VERSION)
        // Lane-level ts is DERIVED (max entry ts) by real lanes. When the envelope carries one,
        // the merged model must carry the derived value too — otherwise a pure adoption looks
        // dirty to the push phase and the lane echoes (and a theirs-won order merge would
        // publish a stale lane ts).
        val mergedTs = envelope[LaneBlobs.TS_KEY]?.let { fallback ->
            merged.maxOfOrNull { (_, state) ->
                when (state) {
                    is LaneMerge.EntryState.Present -> (state.json[LaneBlobs.TS_KEY] as? JsonPrimitive)?.longOrNull ?: 0L
                    is LaneMerge.EntryState.Tomb -> state.ts
                    LaneMerge.EntryState.Absent -> 0L
                }
            }?.let { JsonPrimitive(it) } ?: fallback
        }
        return when (kind) {
            LaneBlobs.Kind.ENTRIES -> buildJsonObject {
                put("version", version)
                mergedTs?.let { put(LaneBlobs.TS_KEY, it) }
                (orderOverride ?: envelope["order"])?.let { put("order", it) }
                put(
                    "entries",
                    buildJsonArray {
                        merged.forEach { (uuid, state) ->
                            when (state) {
                                is LaneMerge.EntryState.Present -> add(
                                    JsonObject(state.json + ("uuid" to JsonPrimitive(uuid))),
                                )
                                is LaneMerge.EntryState.Tomb -> add(
                                    buildJsonObject {
                                        put("uuid", uuid)
                                        put(LaneBlobs.DELETED_KEY, true)
                                        put(LaneBlobs.TS_KEY, state.ts)
                                    },
                                )
                                LaneMerge.EntryState.Absent -> {}
                            }
                        }
                    },
                )
            }
            LaneBlobs.Kind.SETTINGS_MAP -> buildJsonObject {
                put("version", version)
                put(
                    "settings",
                    buildJsonObject {
                        merged.forEach { (key, state) ->
                            when (state) {
                                is LaneMerge.EntryState.Present -> put(key, state.json)
                                is LaneMerge.EntryState.Tomb -> put(
                                    key,
                                    buildJsonObject {
                                        put(LaneBlobs.DELETED_KEY, true)
                                        put(LaneBlobs.TS_KEY, state.ts)
                                    },
                                )
                                LaneMerge.EntryState.Absent -> {}
                            }
                        }
                    },
                )
            }
            LaneBlobs.Kind.SEQUENCE -> throw UnsupportedOperationException("M2 scope")
        }
    }

    private fun stateOf(obj: JsonObject): LaneMerge.EntryState {
        val deleted = obj[LaneBlobs.DELETED_KEY]
        val isTomb = deleted is JsonPrimitive && !deleted.isString && deleted.content == "true"
        return if (isTomb) {
            LaneMerge.EntryState.Tomb(obj[LaneBlobs.TS_KEY]?.jsonPrimitive?.long ?: 0L)
        } else {
            LaneMerge.EntryState.Present(obj)
        }
    }
}
