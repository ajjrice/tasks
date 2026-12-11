package org.tasks.mcp

import com.todoroo.astrid.core.SortHelper
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.tasks.TaskRequests
import org.tasks.analytics.Reporting
import org.tasks.api.ApiPage
import org.tasks.api.ApiQueryEngine
import org.tasks.api.TaskQuery
import org.tasks.api.TaskRow
import org.tasks.api.findTasks
import org.tasks.broadcast.RefreshBroadcaster
import org.tasks.caldav.CaldavClientProvider
import org.tasks.caldav.settings.LaneDesignations
import org.tasks.caldav.settings.LaneReport
import org.tasks.caldav.settings.LaneWire
import org.tasks.caldav.settings.SettingsSyncCoordinator
import org.tasks.caldav.settings.SettingsSyncLog
import org.tasks.data.TaskContainer
import org.tasks.data.TaskListQuery
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.FilterDao
import org.tasks.data.dao.LocationDao
import org.tasks.data.dao.TagDataDao
import org.tasks.data.dao.TaskDao
import org.tasks.data.fetchTasks
import org.tasks.filters.CaldavFilter
import org.tasks.filters.CustomFilter
import org.tasks.filters.Filter
import org.tasks.filters.FilterPreferenceCodec
import org.tasks.filters.MyTasksFilter
import org.tasks.filters.NotificationsFilter
import org.tasks.filters.PlaceFilter
import org.tasks.filters.RecentlyModifiedFilter
import org.tasks.filters.SnoozedFilter
import org.tasks.filters.TagFilter
import org.tasks.filters.TodayFilter
import org.tasks.filters.key
import org.tasks.preferences.FilterPreferences
import org.tasks.preferences.QueryPreferences
import org.tasks.preferences.TasksPreferences
import org.tasks.sync.SyncRunner
import org.tasks.sync.SyncSource
import org.tasks.viewmodel.SortSettingsViewModel
import org.tasks.viewmodel.SortSettingsViewModel.Companion.toSortName
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey

/**
 * Agent-facing surface for the settings-sync engine (SPEC-mcp-settings-sync D-M2).
 *
 * Mirrors [DatabaseFiltersApi]'s shape: suspend functions over the app's own state, plain
 * data rows, `require`-based error strings that name the recovery step. Everything reads and
 * writes through the engine's own facades — [SettingsSyncCoordinator] for lane state and the
 * lane pass, [SortSettingsViewModel]'s preference path for view settings — so MCP edits are
 * indistinguishable from UI edits to the lane change-detection (ground rules: never touch
 * lane blobs or the state store directly).
 *
 * Display fidelity (D-M7): [displayTasks] renders a view through exactly the code the task
 * list uses — [FilterPreferences] for the view's own rules (D-M7.5), [TaskListQuery.getQuery]
 * + [fetchTasks] for the rows and their rendered order — never a reimplementation.
 */
class DatabaseSettingsSyncApi(
    private val settingsSync: SettingsSyncCoordinator,
    private val designations: LaneDesignations,
    private val syncLog: SettingsSyncLog,
    private val caldavDao: CaldavDao,
    private val filterDao: FilterDao,
    private val tagDataDao: TagDataDao,
    private val locationDao: LocationDao,
    private val taskDao: TaskDao,
    private val tasksPreferences: TasksPreferences,
    private val globalPreferences: QueryPreferences,
    private val codec: FilterPreferenceCodec,
    private val clientProvider: CaldavClientProvider,
    private val syncRunner: SyncRunner,
    private val reporting: Reporting,
    private val broadcaster: RefreshBroadcaster,
    private val taskRequests: TaskRequests,
    private val engine: ApiQueryEngine,
) {

    companion object {
        /** Sort/group vocabulary (D-M5): UI semantics, never the numeric wire format. */
        val SORT_VOCABULARY = listOf(
            "alpha", "due", "importance", "modified", "created", "start", "completed", "manual",
        )
        val GROUP_VOCABULARY = listOf("none", "due", "start", "list", "importance", "alpha")

        private val SORT_NAMES = mapOf(
            "alpha" to SortHelper.SORT_ALPHA,
            "due" to SortHelper.SORT_DUE,
            "importance" to SortHelper.SORT_IMPORTANCE,
            "modified" to SortHelper.SORT_MODIFIED,
            "created" to SortHelper.SORT_CREATED,
            "start" to SortHelper.SORT_START,
            "completed" to SortHelper.SORT_COMPLETED,
        )
        private val GROUP_NAMES = mapOf(
            "none" to SortHelper.GROUP_NONE,
            "due" to SortHelper.SORT_DUE,
            "start" to SortHelper.SORT_START,
            "list" to SortHelper.SORT_LIST,
            "importance" to SortHelper.SORT_IMPORTANCE,
            "alpha" to SortHelper.SORT_ALPHA,
        )

        private const val ROW_CHUNK = 500
    }

    // ---------------------------------------------------------------- status

    @Serializable
    data class StatusRow(
        val lane: String,
        val live: Boolean,
        @SerialName("host_account_id") val hostAccountId: Long?,
        @SerialName("host_account_name") val hostAccountName: String?,
        @SerialName("host_account_error") val hostAccountError: String?,
        @SerialName("server_present") val serverPresent: Boolean,
        @SerialName("server_twin") val serverTwin: String?,
        @SerialName("local_lane_ts") val localLaneTs: Long?,
        @SerialName("last_sync_at_ms") val lastSyncAtMs: Long?,
        @SerialName("next_push_earliest_at_ms") val nextPushEarliestAtMs: Long?,
        @SerialName("last_outcome") val lastOutcome: String?,
        @SerialName("last_outcome_detail") val lastOutcomeDetail: String?,
    )

    /** One row per registered lane; never errors on an unhosted lane (D-M1). */
    suspend fun laneStatuses(): List<StatusRow> =
        settingsSync.laneStatuses().map { status ->
            val last = syncLog.snapshot().lastOrNull { it.lane == status.lane }
            StatusRow(
                lane = status.lane,
                live = status.live,
                hostAccountId = status.hostAccountId.takeIf { it > 0L },
                hostAccountName = status.hostAccountName,
                hostAccountError = status.hostAccountError,
                serverPresent = status.serverPresent,
                serverTwin = status.serverTwin,
                localLaneTs = status.localLaneTs,
                lastSyncAtMs = status.lastSyncAtMs,
                nextPushEarliestAtMs = status.nextPushEarliestAtMs,
                lastOutcome = last?.level?.name?.lowercase(),
                lastOutcomeDetail = last?.text,
            )
        }

    // ------------------------------------------------------------------- log

    @Serializable
    data class LogRow(
        val at: Long,
        val lane: String,
        val level: String,
        val text: String,
    )

    /** Ring-buffer tail, newest first, with the D-M1 filters. */
    fun log(sinceAtMs: Long?, lane: String?, level: String?, limit: Int, offset: Int): ApiPage<LogRow> {
        lane?.let {
            require(it in LaneWire.PAYLOAD_NAMES) {
                "Unknown lane '$it' - read get_settings_sync_status for the lane names"
            }
        }
        level?.let {
            require(SettingsSyncLog.Level.values().any { l -> l.name.equals(level, ignoreCase = true) }) {
                "Unknown level '$level' - use info, warn, or error"
            }
        }
        val matched = syncLog.snapshot().asReversed()
            .filter { sinceAtMs == null || it.atMs >= sinceAtMs }
            .filter { lane == null || it.lane == lane }
            .filter { level == null || it.level.name.equals(level, ignoreCase = true) }
            .map { LogRow(it.atMs, it.lane, it.level.name.lowercase(), it.text) }
        return ApiPage(matched.drop(offset).take(limit), matched.size, limit, offset)
    }

    // -------------------------------------------------------------- sync now

    @Serializable
    data class LaneOutcomeRow(
        val lane: String,
        val outcome: String,
        val detail: String? = null,
    )

    @Serializable
    data class AccountSyncRow(
        @SerialName("account_id") val accountId: Long,
        val name: String?,
        val error: String? = null,
        val lanes: List<LaneOutcomeRow> = emptyList(),
    )

    @Serializable
    data class SyncNowResult(
        val busy: Boolean,
        val forced: Boolean,
        val accounts: List<AccountSyncRow> = emptyList(),
    )

    /**
     * Manual lane-only pass (D-M3): the SyncRunner mutex is held for the duration so lanes
     * hitch exactly like the periodic pass, but no task pull runs. `force` is the explicit
     * rate-limit override (D-M4): false honors the engine's 30 s gate per lane (outcome
     * `skipped_rate_limit`), true bypasses it. If the mutex is held the call reports `busy`
     * and does not queue.
     */
    suspend fun syncNow(force: Boolean): SyncNowResult {
        val hosts = designatedHosts()
        val rows = mutableListOf<AccountSyncRow>()
        val ran = syncRunner.tryLanePass(SyncSource.MCP) {
            hosts.forEach { accountId -> rows += syncAccountLanes(accountId, force) }
        }
        return SyncNowResult(busy = !ran, forced = force, accounts = rows)
    }

    private suspend fun designatedHosts(): List<Long> =
        LaneWire.PAYLOAD_NAMES
            .map { designations.storeAccountId(it) }
            .filter { it > 0L }
            .distinct()

    private suspend fun syncAccountLanes(accountId: Long, force: Boolean): AccountSyncRow {
        val account = caldavDao.getAccount(accountId)
            ?: return AccountSyncRow(accountId, null, "account $accountId no longer exists")
        return try {
            val client = clientProvider.forAccount(account, null)
            // manual=true is the engine's rate-limit bypass (SettingsLaneEngine.syncPass);
            // D-M4 maps the MCP `force` flag onto it and nothing else.
            val reports: List<LaneReport> = settingsSync.syncLanes(account, client, manual = force)
            AccountSyncRow(
                accountId = accountId,
                name = account.name,
                lanes = reports.map { LaneOutcomeRow(it.lane, it.outcome.name.lowercase(), it.detail) },
            )
        } catch (e: Exception) {
            AccountSyncRow(accountId, account.name, "lane pass failed: ${e.message}")
        }
    }

    // ---------------------------------------------------------- designations

    @Serializable
    data class DesignationResult(
        val lane: String,
        @SerialName("account_id") val accountId: Long,
        val warning: String? = null,
    )

    suspend fun setLaneDesignation(lane: String, accountId: Long): DesignationResult {
        require(lane in LaneWire.PAYLOAD_NAMES) {
            "Unknown lane '$lane' - read get_settings_sync_status for the lane names"
        }
        require(lane in SettingsSyncCoordinator.LIVE_LANES) {
            "Lane '$lane' is not implemented yet, so it cannot be hosted"
        }
        require(accountId >= 0L) { "account_id must be 0 (unhost) or a local account id" }
        if (accountId > 0L) {
            val account = caldavDao.getAccount(accountId)
            requireNotNull(account) {
                "No account with id $accountId - read list_accounts to see which accounts exist"
            }
        }
        designations.setStoreAccountId(lane, accountId)
        // The handshake populates lazily (parent-spec semantics); flag a cold target so the
        // agent knows the first sync_settings_now will seed rather than merge.
        val warning = if (accountId > 0L) {
            val status = settingsSync.laneStatuses().firstOrNull { it.lane == lane }
            if (status?.serverPresent != true) {
                "account $accountId has no '$lane' property on the server yet; the next " +
                    "sync_settings_now pass will publish it"
            } else {
                null
            }
        } else {
            "lane '$lane' is now unhosted on this device; it stays silent until designated again"
        }
        return DesignationResult(lane, accountId, warning)
    }

    // --------------------------------------------------------- view settings

    @Serializable
    data class ViewSettingsRow(
        val view: String,
        val name: String?,
        val type: String?,
        val ts: Long?,
        val overrides: List<String>,
        @SerialName("effective_sort") val effectiveSort: String,
        @SerialName("effective_sort_ascending") val effectiveSortAscending: Boolean,
        @SerialName("effective_manual_sort") val effectiveManualSort: Boolean,
        @SerialName("effective_group") val effectiveGroup: String,
        @SerialName("effective_group_ascending") val effectiveGroupAscending: Boolean,
        @SerialName("effective_completed_at_bottom") val effectiveCompletedAtBottom: Boolean,
        @SerialName("effective_show_completed") val effectiveShowCompleted: Boolean,
        @SerialName("effective_show_completed_subtasks") val effectiveShowCompletedSubtasks: Boolean,
        @SerialName("effective_show_hidden") val effectiveShowHidden: Boolean,
        @SerialName("effective_show_blocked") val effectiveShowBlocked: Boolean,
    )

    suspend fun viewSettings(viewId: String?, limit: Int, offset: Int): ApiPage<ViewSettingsRow> {
        val keys = if (viewId != null) {
            listOf(resolveView(viewId).key)
        } else {
            storedViewKeys()
        }
        val rows = keys.map { viewRow(it) }
        return ApiPage(rows.drop(offset).take(limit), rows.size, limit, offset)
    }

    /** The view the user has open per the recorded selection; null when nothing is recorded. */
    suspend fun currentView(): ViewInfo? {
        val stored = tasksPreferences.get(TasksPreferences.lastViewedList, "")
        if (stored.isBlank()) return null
        val filter = codec.decode(stored) ?: return null
        return ViewInfo(filter.key(), filter.title, viewType(filter))
    }

    private suspend fun viewRow(filterKey: String): ViewSettingsRow {
        val prefs = FilterPreferences(globalPreferences, tasksPreferences, filterKey)
        val resolved = runCatching { filterForKey(filterKey) }.getOrNull()
        return ViewSettingsRow(
            view = filterKey,
            name = resolved?.title,
            type = resolved?.let { viewType(it) },
            ts = tasksPreferences
                .get(longPreferencesKey(FilterPreferences.tsKeyOf(filterKey)), 0L)
                .takeIf { it > 0L },
            overrides = storedOverrides(filterKey),
            effectiveSort = if (prefs.isManualSort) "manual" else prefs.sortMode.toSortName(),
            effectiveSortAscending = prefs.sortAscending,
            effectiveManualSort = prefs.isManualSort,
            effectiveGroup = prefs.groupMode.toSortName(),
            effectiveGroupAscending = prefs.groupAscending,
            effectiveCompletedAtBottom = prefs.completedTasksAtBottom,
            effectiveShowCompleted = prefs.showCompleted,
            effectiveShowCompletedSubtasks = prefs.showCompletedSubtasks,
            effectiveShowHidden = prefs.showHidden,
            effectiveShowBlocked = prefs.showBlocked,
        )
    }

    data class ViewChanges(
        val sort: String? = null,
        val sortAscending: Boolean? = null,
        val group: String? = null,
        val groupAscending: Boolean? = null,
        val completedAtBottom: Boolean? = null,
        val showCompleted: Boolean? = null,
        val showCompletedSubtasks: Boolean? = null,
        val showHidden: Boolean? = null,
        val showBlocked: Boolean? = null,
    ) {
        fun isEmpty(): Boolean =
            sort == null && sortAscending == null && group == null && groupAscending == null &&
                completedAtBottom == null && showCompleted == null &&
                showCompletedSubtasks == null && showHidden == null && showBlocked == null
    }

    @Serializable
    data class ViewSettingsResult(
        val settings: ViewSettingsRow,
        val warning: String? = null,
    )

    /**
     * Writes through the sort sheet's own view-model ([SortSettingsViewModel]) bound to the
     * target view's [FilterPreferences]: the same setters, the same interlocks (a real sort
     * clears manual, a group clears manual, ascending defaults per mode) and the same
     * ts-stamp + refresh-broadcast behavior the UI produces (D-M5). Visibility flags follow
     * the app's own data model: the sheet writes them through to the global preferences
     * unless the view keeps its own — exactly what the on-screen sort sheet does.
     */
    suspend fun changeViewSettings(viewId: String, changes: ViewChanges): ViewSettingsResult {
        val view = resolveView(viewId)
        require(!changes.isEmpty()) {
            "Nothing to change: send at least one of sort, sort_ascending, group, " +
                "group_ascending, completed_at_bottom, show_completed, " +
                "show_completed_subtasks, show_hidden, show_blocked"
        }
        changes.sort?.let {
            require(it in SORT_VOCABULARY) {
                "Unknown sort '$it' - use one of ${SORT_VOCABULARY.joinToString()}"
            }
        }
        changes.group?.let {
            require(it in GROUP_VOCABULARY) {
                "Unknown group '$it' - use one of ${GROUP_VOCABULARY.joinToString()}"
            }
        }
        val prefs = FilterPreferences(globalPreferences, tasksPreferences, view.key)
        val sheet = SortSettingsViewModel(prefs, reporting, broadcaster)
        changes.group?.let { sheet.setGroupMode(GROUP_NAMES.getValue(it)) }
        when (changes.sort) {
            null -> Unit
            "manual" -> sheet.setManual(true)
            else -> sheet.setSortMode(SORT_NAMES.getValue(changes.sort))
        }
        changes.sortAscending?.let { sheet.setSortAscending(it) }
        changes.groupAscending?.let { sheet.setGroupAscending(it) }
        changes.completedAtBottom?.let { sheet.setCompletedAtBottom(it) }
        changes.showCompleted?.let { sheet.setShowCompleted(it) }
        changes.showCompletedSubtasks?.let { sheet.setShowCompletedSubtasks(it) }
        changes.showHidden?.let { sheet.setShowHidden(it) }
        changes.showBlocked?.let { sheet.setShowBlocked(it) }
        val perListSortActive = tasksPreferences.get(TasksPreferences.taskListPerListSort, false)
        return ViewSettingsResult(
            settings = viewRow(view.key),
            warning = if (perListSortActive) {
                null
            } else {
                "the app is currently rendering lists from the global sort settings " +
                    "(Settings -> Task list -> per-list sorting is off), so this change is " +
                    "stored and synced but not yet visible in the list"
            },
        )
    }

    // --------------------------------------------------------- current view

    @Serializable
    data class CurrentViewResult(
        val view: String,
        val name: String?,
        val type: String,
        val live: Boolean,
    )

    /**
     * Records the current-view preference (what the drawer mirror in App writes, so
     * get_selected_filter and app restarts agree) and asks the running UI to navigate.
     * `live` false means no UI was listening: the recorded view changed, the screen did not.
     */
    suspend fun setCurrentView(viewId: String): CurrentViewResult {
        val view = resolveView(viewId)
        val encoded = codec.encode(view.filter)
        requireNotNull(encoded) { "the app cannot encode view '$viewId' as a selection" }
        tasksPreferences.set(TasksPreferences.lastViewedList, encoded)
        val live = taskRequests.showFilter(encoded)
        return CurrentViewResult(view.key, view.filter.title, viewType(view.filter), live)
    }

    // -------------------------------------------------------- display (D-M7)

    @Serializable
    data class ViewInfo(
        val id: String,
        val name: String?,
        val type: String,
    )

    @Serializable
    data class HiddenCounts(
        val blocked: Int,
        val completed: Int,
        val folded: Int,
    )

    @Serializable
    data class DisplayContext(
        val view: ViewInfo,
        val sort: String,
        @SerialName("sort_ascending") val sortAscending: Boolean,
        @SerialName("manual_sort") val manualSort: Boolean,
        val group: String,
        @SerialName("show_completed") val showCompleted: Boolean,
        @SerialName("show_completed_subtasks") val showCompletedSubtasks: Boolean,
        @SerialName("show_hidden") val showHidden: Boolean,
        @SerialName("show_blocked") val showBlocked: Boolean,
        @SerialName("completed_at_bottom") val completedAtBottom: Boolean,
        @SerialName("hidden_counts") val hiddenCounts: HiddenCounts,
    )

    class DisplayResult(val page: ApiPage<TaskRow>, val context: DisplayContext)

    /**
     * The view as the user sees it (D-M7): rows and order come from the task list's own query
     * path with the displayed view's OWN rules (D-M7.5) — [FilterPreferences] for the view key
     * when the per-list gate is on (exactly the ViewModel's resolution), global preferences
     * when it is off. [DisplayContext] echoes the rules and counts what the rules keep off the
     * board, so agents never conclude "they don't exist".
     */
    suspend fun displayTasks(viewId: String?, limit: Int, offset: Int): DisplayResult {
        val view = resolveView(viewId ?: "current")
        val perListSortActive = tasksPreferences.get(TasksPreferences.taskListPerListSort, false)
        val prefs: QueryPreferences =
            if (perListSortActive) {
                FilterPreferences(globalPreferences, tasksPreferences, view.key)
            } else {
                globalPreferences
            }
        val visible = taskDao.fetchTasks(prefs, view.filter)
        val visibleIds = visible.map(TaskContainer::id)

        // Hidden accounting: the same view with every visibility rule open, folded and
        // unfolded, so each hidden row is attributed to the rule that hides it.
        val showAll = object : QueryPreferences by globalPreferences {
            override var showCompleted: Boolean
                get() = true
                set(_) {}

            override var showCompletedSubtasks: Boolean
                get() = true
                set(_) {}

            override var showHidden: Boolean
                get() = true
                set(_) {}

            override var showBlocked: Boolean
                get() = true
                set(_) {}
        }
        val everything = taskDao.fetchTasks(
            TaskListQuery.getQuery(showAll, view.filter, showCollapsed = true),
        )
        val unfoldedIds = taskDao
            .fetchTasks(TaskListQuery.getQuery(showAll, view.filter, showCollapsed = false))
            .mapTo(mutableSetOf()) { it.id }
        val visibleIdSet = visibleIds.toSet()
        var blocked = 0
        var completed = 0
        var folded = 0
        everything.forEach { row ->
            if (row.id in visibleIdSet) return@forEach
            when {
                row.id !in unfoldedIds -> folded++
                row.isCompleted -> completed++
                row.isBlocked -> blocked++
            }
        }

        val ordered = rowsFor(visibleIds)
        val page = ApiPage(ordered.drop(offset).take(limit), ordered.size, limit, offset)
        val context = DisplayContext(
            view = ViewInfo(view.key, view.filter.title, viewType(view.filter)),
            sort = if (prefs.isManualSort) "manual" else prefs.sortMode.toSortName(),
            sortAscending = prefs.sortAscending,
            manualSort = prefs.isManualSort,
            group = prefs.groupMode.toSortName(),
            showCompleted = prefs.showCompleted,
            showCompletedSubtasks = prefs.showCompletedSubtasks,
            showHidden = prefs.showHidden,
            showBlocked = prefs.showBlocked,
            completedAtBottom = prefs.completedTasksAtBottom,
            hiddenCounts = HiddenCounts(blocked, completed, folded),
        )
        return DisplayResult(page, context)
    }

    /** Full task rows for the displayed ids, in display order. */
    private suspend fun rowsFor(ids: List<Long>): List<TaskRow> {
        if (ids.isEmpty()) return emptyList()
        val byId = HashMap<Long, TaskRow>()
        ids.chunked(ROW_CHUNK).forEach { chunk ->
            engine.findTasks(TaskQuery(ids = chunk, status = "any", limit = chunk.size))
                .rows
                .forEach { row -> byId[row.id] = row }
        }
        return ids.mapNotNull { byId[it] }
    }

    // -------------------------------------------------------------- plumbing

    private class ResolvedView(val filter: Filter, val key: String)

    /**
     * Accepts view keys as reported by [viewSettings]/get_selected_filter (`custom_<uuid>`,
     * `list_<uuid>`, `tag_<remoteId>`, `place_<uid>`, `builtin_*`), the literal "current",
     * or — only via [displayTasks]' default path — falls back through the recorded selection
     * to the app's startup default (D-M7 resolution order).
     */
    private suspend fun resolveView(viewId: String): ResolvedView {
        if (viewId == "current") {
            val stored = tasksPreferences.get(TasksPreferences.lastViewedList, "")
            require(stored.isNotBlank()) {
                "No view is currently selected in the app (search and the empty view are " +
                    "never recorded). Pass an explicit view id instead."
            }
            val filter = codec.decode(stored)
                ?: error("the recorded current view ('$stored') no longer resolves")
            return ResolvedView(filter, filter.key())
        }
        val filter = filterForKey(viewId)
            ?: throw IllegalArgumentException(
                "No view with id '$viewId'. Use a view key as reported by " +
                    "get_list_view_settings and get_selected_filter (for example " +
                    "'custom_<uuid>', 'list_<uuid>', 'tag_<name>', 'builtin_today'), the " +
                    "literal \"current\" for the view the user has open, or list_filters " +
                    "for saved filter ids.",
            )
        return ResolvedView(filter, filter.key())
    }

    private suspend fun filterForKey(key: String): Filter? = when {
        key.startsWith("custom_") -> {
            val tail = key.removePrefix("custom_")
            val entity = filterDao.getByUuid(tail)
                ?: tail.toLongOrNull()?.let { filterDao.getById(it) }
            entity?.let { CustomFilter(it) }
        }
        key.startsWith("list_") -> {
            val tail = key.removePrefix("list_")
            // uuid form (uuids are dash-formatted, no underscores); identity-less placeholder
            // calendars keep the legacy <account>_<uuid> form (see CaldavCalendar.filterPreferencesKey)
            val uuid = tail.substringAfterLast('_')
            val calendar = caldavDao.getCalendarByUuid(uuid)
            val account = calendar?.account?.let { caldavDao.getAccountByUuid(it) }
                ?: tail.substringBeforeLast('_').toLongOrNull()?.let { caldavDao.getAccount(it) }
            if (calendar != null && account != null) CaldavFilter(calendar, account) else null
        }
        key.startsWith("tag_") ->
            tagDataDao.getByUuid(key.removePrefix("tag_"))?.let { TagFilter(it) } // uuid == remoteId
        key.startsWith("place_") ->
            locationDao.getByUid(key.removePrefix("place_"))?.let { PlaceFilter(it) }
        key == "builtin_my_tasks" -> MyTasksFilter.create()
        key == "builtin_today" -> TodayFilter.create()
        key == "builtin_recently_modified" -> RecentlyModifiedFilter.create()
        key == "builtin_snoozed" -> SnoozedFilter.create()
        key == "builtin_notifications" -> NotificationsFilter.create()
        else -> null
    }

    private fun viewType(filter: Filter): String = when (filter) {
        is CustomFilter -> "custom_filter"
        is CaldavFilter -> "list"
        is TagFilter -> "tag"
        is PlaceFilter -> "place"
        else -> "builtin"
    }

    /** View keys that carry stored per-list view settings (the view lane's key space). */
    private suspend fun storedViewKeys(): List<String> {
        val prefix = "${FilterPreferences.KEY_PREFIX}_"
        val snapshot = tasksPreferences.snapshot()
        val keys = mutableSetOf<String>()
        snapshot.keyNames().forEach { name ->
            if (!name.startsWith(prefix)) return@forEach
            val tail = name.removePrefix(prefix)
            for (suffix in FilterPreferences.VIEW_SUFFIXES + FilterPreferences.TS_SUFFIX) {
                val marker = "_$suffix"
                if (tail.endsWith(marker) && tail.length > marker.length) {
                    keys += tail.removeSuffix(marker)
                    break
                }
            }
        }
        return keys.sorted()
    }

    private suspend fun storedOverrides(filterKey: String): List<String> {
        val snapshot = tasksPreferences.snapshot()
        return FilterPreferences.VIEW_SUFFIXES.filter { suffix ->
            val key = "${FilterPreferences.KEY_PREFIX}_${filterKey}_$suffix"
            if (suffix in FilterPreferences.INT_SUFFIXES) {
                snapshot.raw(intPreferencesKey(key)) != null
            } else {
                snapshot.raw(booleanPreferencesKey(key)) != null
            }
        }
    }
}
