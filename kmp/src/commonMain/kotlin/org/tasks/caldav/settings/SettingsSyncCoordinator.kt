package org.tasks.caldav.settings

import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.tasks.broadcast.RefreshBroadcaster
import org.tasks.caldav.CaldavClient
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.FilterDao
import org.tasks.data.entity.CaldavAccount
import org.tasks.preferences.TasksPreferences

/**
 * The sync-pass hitch (DD8): decides whether the account being synced hosts any settings lane
 * and, if so, drives [SettingsLaneEngine] on the already-open [CaldavClient].
 *
 * A lane is only live where the user designated its store (SPEC D5 / DD2) — an account on this
 * device holding a designation. Lanes without a designation are silent everywhere until the
 * M1d.2 switches set one; the engine's per-pass clock and the [LaneStateStore] handle rate
 * limiting and crash-safe resumption from here down.
 *
 * Only implemented lanes are constructed; unimplemented lanes have no switch and no host by
 * construction (DD10 "greyed until live" is enforced at the engine boundary, not just the UI).
 */
class SettingsSyncCoordinator(
    private val tasksPreferences: TasksPreferences,
    private val caldavDao: CaldavDao,
    private val filterDao: FilterDao,
    private val filterTombstones: FilterTombstones,
    private val syncLog: SettingsSyncLog,
    private val designations: LaneDesignations,
    private val stateStore: LaneStateStore,
    // M1d.5: applied server changes must re-read open panes and active lists, exactly like any
    // external change. Null in tests that assert only on the sync log.
    private val refreshBroadcaster: RefreshBroadcaster? = null,
) {

    /**
     * D9 handshake gate: identity seeding is lane work — only accounts hosting a designated
     * lane write list-uuid properties (DD8 designation doctrine; undesignated accounts stay
     * byte-identical to pre-lane behavior). Adopting a server-published identity is always
     * allowed: the value rides the existing home PROPFIND, so it costs no extra request.
     */
    suspend fun hostsAnyLane(account: CaldavAccount): Boolean {
        val accountId = account.id ?: return false
        return LaneWire.PAYLOAD_NAMES.any { designations.storeAccountId(it) == accountId }
    }

    /**
     * MCP settings surface (SPEC-mcp-settings-sync D-M1/D-M3): the lanes this pass actually
     * drove, so a manual lane pass can report per-lane outcomes without scraping the debug
     * log. The periodic hitch (DD8) ignores the return value.
     */
    suspend fun syncLanes(account: CaldavAccount, client: CaldavClient, manual: Boolean): List<LaneReport> {
        val accountUuid = account.uuid ?: return emptyList()
        val accountId = account.id ?: return emptyList()

        val lanes = mutableListOf<SettingsLane>()
        // D9/DD11 identity snapshot shared by the filter codec and the view lane owner-key
        // translation; refreshed once per pass (the collection loop with the D9 handshake has
        // already run when this executes — SettingsSyncCoordinator hitches after it, DD8).
        val needsIdentity = designations.storeAccountId(LaneWire.FILTER_SETTINGS) == accountId ||
            designations.storeAccountId(LaneWire.LIST_VIEW_SETTINGS) == accountId
        val identity = if (needsIdentity) {
            DaoFilterRefResolver(caldavDao).also { it.refresh() }
        } else {
            null
        }
        if (designations.storeAccountId(LaneWire.FILTER_SETTINGS) == accountId && identity != null) {
            lanes += FilterSettingsLane(filterDao, identity, filterTombstones, syncLog)
        }
        if (designations.storeAccountId(LaneWire.LIST_VIEW_SETTINGS) == accountId) {
            lanes += ViewSettingsLane(tasksPreferences, ViewTombstones(tasksPreferences), syncLog, identity)
        }
        if (designations.storeAccountId(LaneWire.LIST_ORDERING) == accountId) {
            lanes += ListOrderingLane(caldavDao, accountUuid, syncLog)
        }
        if (lanes.isEmpty()) return emptyList()

        val principal = client.principal()
        if (principal == null) {
            syncLog.warn(LaneWire.FILTER_SETTINGS, "no principal URL on $accountUuid; lane pass skipped")
            return emptyList()
        }

        val minIntervalMillis =
            tasksPreferences.get(MIN_INTERVAL_SEC, DEFAULT_MIN_INTERVAL_SEC) * 1000L
        val engine = SettingsLaneEngine(LaneCalDavTransport(client), stateStore, minIntervalMillis)
        val reports = try {
            engine.syncPass(principal, accountUuid, lanes, manual)
        } catch (e: Exception) {
            // Lane failure must never fail the task sync it hitches (DD8); it is logged, not thrown.
            lanes.forEach { syncLog.error(it.wireName, "lane pass failed: ${e.message}") }
            return lanes.map { LaneReport(it.wireName, LaneOutcome.PUSH_REFUSED, "pass failed: ${e.message}") }
        }
        reports.forEach { report ->
            val detail = report.detail?.let { ": $it" } ?: ""
            when (report.outcome) {
                LaneOutcome.PULLED, LaneOutcome.PUSHED, LaneOutcome.NO_SERVER_CHANGE ->
                    syncLog.info(report.lane, report.outcome.name.lowercase() + detail)
                LaneOutcome.PULL_REFUSED, LaneOutcome.PUSH_REFUSED, LaneOutcome.PUSH_UNVERIFIED ->
                    syncLog.warn(report.lane, report.outcome.name.lowercase() + detail)
                LaneOutcome.SKIPPED_RATE_LIMIT, LaneOutcome.INACTIVE -> {
                    // Deliberately unlogged: rate-limit heartbeats would flush the ring buffer.
                }
            }
        }
        // PULLED applied server content into local tables the UI reads once (no Room flows on
        // these DAOs) — the established refresh signal re-reads every dependent view model.
        if (reports.any { it.outcome == LaneOutcome.PULLED }) {
            refreshBroadcaster?.broadcastRefresh()
        }
        return reports
    }

    /**
     * Read-only lane observability for the MCP settings surface: one row per registered lane —
     * live flag, designated host, engine state-store fields, and the local lane stamp derived
     * from the live lanes' own [SettingsLane.localModel] (the same derivation the push side
     * uses, never a reimplementation). Access stays inside the lane subsystem: MCP reads this,
     * never the state store directly (SPEC ground rules).
     */
    suspend fun laneStatuses(): List<LaneStatus> {
        val minIntervalMillis =
            tasksPreferences.get(MIN_INTERVAL_SEC, DEFAULT_MIN_INTERVAL_SEC) * 1000L
        return LaneWire.PAYLOAD_NAMES.map { wireName ->
            val hostAccountId = designations.storeAccountId(wireName)
            val live = wireName in LIVE_LANES
            val account = if (hostAccountId > 0L) caldavDao.getAccount(hostAccountId) else null
            val accountUuid = account?.uuid
            val twin = if (live && accountUuid != null) {
                stateStore.get(stateKey(accountUuid, wireName, "twin"))
            } else {
                null
            }
            val last = if (live && accountUuid != null) {
                stateStore.get(stateKey(accountUuid, wireName, "last"))?.toLongOrNull()
            } else {
                null
            }
            LaneStatus(
                lane = wireName,
                live = live,
                hostAccountId = hostAccountId,
                hostAccountName = account?.name,
                hostAccountError = account?.error,
                serverTwin = twin,
                serverPresent = twin != null,
                lastSyncAtMs = last,
                nextPushEarliestAtMs = last?.plus(minIntervalMillis),
                localLaneTs = localLaneTs(wireName, account),
            )
        }
    }

    /**
     * Lane-level ts derived exactly the way the lane itself derives it for push. Null when the
     * lane is inert here (not live, unhosted, or nothing local to store yet).
     */
    private suspend fun localLaneTs(wireName: String, account: CaldavAccount?): Long? {        if (account?.uuid == null || wireName !in LIVE_LANES) return null
        val accountId = account.id ?: return null
        val needsIdentity = wireName == LaneWire.FILTER_SETTINGS || wireName == LaneWire.LIST_VIEW_SETTINGS
        val identity = if (needsIdentity) {
            DaoFilterRefResolver(caldavDao).also { it.refresh() }
        } else {
            null
        }
        val lane: SettingsLane? = when (wireName) {
            LaneWire.FILTER_SETTINGS ->
                identity?.let { FilterSettingsLane(filterDao, it, filterTombstones, syncLog) }
            LaneWire.LIST_VIEW_SETTINGS ->
                ViewSettingsLane(tasksPreferences, ViewTombstones(tasksPreferences), syncLog, identity)
            LaneWire.LIST_ORDERING -> ListOrderingLane(caldavDao, account.uuid, syncLog)
            else -> null
        }
        if (lane == null) return null
        val model = runCatching { lane.localModel() }.getOrNull() ?: return null
        return (model["ts"] as? JsonPrimitive)?.longOrNull
    }

    private fun stateKey(accountUuid: String, lane: String, field: String) =
        "lane.$accountUuid.$lane.$field"

    companion object {
        /** DD8 rate-limit preference, seconds; 30 s default. */
        val MIN_INTERVAL_SEC = longPreferencesKey("settings.sync.min.interval")
        const val DEFAULT_MIN_INTERVAL_SEC = 30L

        /** Lanes with an implemented local model (DD10 "greyed until live"). */
        val LIVE_LANES: Set<String> = setOf(
            LaneWire.FILTER_SETTINGS,
            LaneWire.LIST_VIEW_SETTINGS,
            LaneWire.LIST_ORDERING,
        )
    }
}

/** One `get_settings_sync_status` row (SPEC D-M1): engine + designation state for one lane. */
data class LaneStatus(
    val lane: String,
    val live: Boolean,
    /** Local account id hosting the lane on this device, 0 when unhosted (DD2). */
    val hostAccountId: Long,
    val hostAccountName: String?,
    val hostAccountError: String?,
    /** Engine's last-seen server twin rev; presence implies the server property exists. */
    val serverTwin: String?,
    val serverPresent: Boolean,
    val lastSyncAtMs: Long?,
    val nextPushEarliestAtMs: Long?,
    /** Lane-level local stamp derived by the lane itself; null when the lane is inert here. */
    val localLaneTs: Long?,
)

    companion object {
        /** DD8 rate-limit preference, seconds; 30 s default. */
        val MIN_INTERVAL_SEC = longPreferencesKey("settings.sync.min.interval")
        const val DEFAULT_MIN_INTERVAL_SEC = 30L
    }
}
