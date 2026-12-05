package org.tasks.caldav.settings

import androidx.datastore.preferences.core.longPreferencesKey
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

    suspend fun syncLanes(account: CaldavAccount, client: CaldavClient, manual: Boolean) {
        val accountUuid = account.uuid ?: return
        val accountId = account.id ?: return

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
        if (lanes.isEmpty()) return

        val principal = client.principal()
        if (principal == null) {
            syncLog.warn(LaneWire.FILTER_SETTINGS, "no principal URL on $accountUuid; lane pass skipped")
            return
        }

        val minIntervalMillis =
            tasksPreferences.get(MIN_INTERVAL_SEC, DEFAULT_MIN_INTERVAL_SEC) * 1000L
        val engine = SettingsLaneEngine(LaneCalDavTransport(client), stateStore, minIntervalMillis)
        val reports = try {
            engine.syncPass(principal, accountUuid, lanes, manual)
        } catch (e: Exception) {
            // Lane failure must never fail the task sync it hitches (DD8); it is logged, not thrown.
            lanes.forEach { syncLog.error(it.wireName, "lane pass failed: ${e.message}") }
            return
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
    }

    companion object {
        /** DD8 rate-limit preference, seconds; 30 s default. */
        val MIN_INTERVAL_SEC = longPreferencesKey("settings.sync.min.interval")
        const val DEFAULT_MIN_INTERVAL_SEC = 30L
    }
}
