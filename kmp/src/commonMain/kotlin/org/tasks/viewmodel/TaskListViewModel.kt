package org.tasks.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.tasks.compose.throttleLatest
import org.tasks.data.TaskContainer
import org.tasks.data.TaskListQuery.getQuery
import org.tasks.data.TaskSaver
import org.tasks.data.dao.DeletionDao
import org.tasks.data.dao.TaskDao
import org.tasks.data.db.SuspendDbUtils.chunkedMap
import org.tasks.data.entity.Task
import org.tasks.data.fetchTasks
import org.tasks.db.QueryUtils
import org.tasks.filters.AstridOrderingFilter
import org.tasks.filters.EmptyFilter
import org.tasks.filters.Filter
import org.tasks.filters.FilterImpl
import org.tasks.filters.MyTasksFilter
import org.tasks.filters.PickSearchFilter
import org.tasks.filters.SearchFilter
import org.tasks.filters.key
import org.tasks.kmp.org.tasks.time.DateFormatter
import org.tasks.preferences.DefaultQueryPreferences
import org.tasks.preferences.FilterPreferences
import org.tasks.preferences.QueryPreferences
import org.tasks.preferences.TasksPreferences
import org.tasks.service.TaskCompleter
import org.tasks.service.TaskDeleter
import org.tasks.sync.SyncSource
import org.tasks.tasklist.HeaderFormatter
import org.tasks.tasklist.SectionedDataSource
import org.tasks.tasklist.TasksResults
import org.tasks.time.DateTimeUtils2.currentTimeMillis

internal fun QueryPreferences.showingEveryCompletedTask(): QueryPreferences =
    object : QueryPreferences by this {
        override var showCompleted: Boolean
            get() = true
            set(_) {}

        override var showCompletedSubtasks: Boolean
            get() = true
            set(_) {}

        // A completed task carrying the `children` rule with incomplete children projects as
        // blocked; the clear-completed sweep must still see those rows.
        override var showBlocked: Boolean
            get() = true
            set(_) {}
    }

internal suspend fun TaskDao.completedTasksToClear(
    preferences: QueryPreferences,
    filter: Filter,
): List<Task> {
    val deleteFilter = FilterImpl(
        sql = QueryUtils.removeOrder(QueryUtils.showHiddenAndCompleted(filter.sql!!)),
    )
    val visible = fetchTasks(preferences.showingEveryCompletedTask(), deleteFilter)
    val folded = visible.filter(TaskContainer::isCollapsed).map(TaskContainer::id)
    return (visible.map(TaskContainer::task) + fetch(folded.chunkedMap { getChildren(it) }))
        .distinctBy(Task::id)
        .filter(Task::isCompleted)
        .filterNot(Task::readOnly)
}

open class TaskListViewModel(
    private val taskDao: TaskDao,
    private val taskDeleter: TaskDeleter,
    private val deletionDao: DeletionDao,
    private val taskSaver: TaskSaver,
    private val taskCompleter: TaskCompleter,
    private val tasksPreferences: TasksPreferences,
    private val headerFormatter: HeaderFormatter,
    private val queryPreferences: QueryPreferences = DefaultQueryPreferences(),
    /**
     * Value of the per-list sorting gate at construction time. On desktop it
     * is overridden at runtime by collecting the preference flow (see init):
     * the desktop settings pane can flip the gate while this long-lived VM is
     * running, and the list must re-query immediately. Android always passes
     * its own static preference and never writes the desktop key, so there the
     * flow stays at this value and the runtime collection is a no-op.
     */
    private val isPerListSortEnabled: Boolean = false,
    private val createSearchFilter: (String, Set<Long>) -> Filter = { query, excluded ->
        SearchFilter(title = query, query = query, excludedTaskIds = excluded)
    },
    // Pick mode keeps the selected filter's scope in play (drawer switches
    // narrow the pick search) instead of searching all tasks.
    private val createPickSearchFilter: (Filter, String, Set<Long>) -> Filter = {
        base, query, excluded ->
        PickSearchFilter(
            title = base.title,
            base = base,
            query = query,
            excludedTaskIds = excluded,
        )
    },
    refreshFlow: Flow<Unit> = emptyFlow(),
) : ViewModel() {

    data class State(
        val filter: Filter = EmptyFilter(),
        val now: Long = currentTimeMillis(),
        val searchQuery: String? = null,
        // Non-null while the edit pane's "move into another task" panel is
        // choosing an existing task: the search field then hides this task and
        // its whole subtree so it cannot be picked as its own ancestor.
        val pickParentFor: Long? = null,
        val pickParentExcluded: Set<Long> = emptySet(),
        val tasks: TasksResults = TasksResults.Loading,
        val syncOngoing: Boolean = false,
        val collapsed: Set<Long> = setOf(SectionedDataSource.HEADER_COMPLETED),
        val selectedTaskId: Long? = null,
    )

    /** The subset of [State] that the query pipeline and sectioning actually read. */
    private data class QueryKey(
        val filter: Filter,
        val now: Long,
        val searchQuery: String?,
        val pickParentFor: Long?,
        val pickParentExcluded: Set<Long>,
        val collapsed: Set<Long>,
    )

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    private val _perListSortEnabled = MutableStateFlow(isPerListSortEnabled)
    val perListSortEnabled: StateFlow<Boolean> = _perListSortEnabled.asStateFlow()

    fun setFilter(filter: Filter) {
        // The selection belongs to the list being shown; switching lists starts unselected.
        _state.update { it.copy(filter = filter, selectedTaskId = null) }
    }

    /**
     * Single-selection state for the task list (M3 selection list: the selection is the
     * list's own state, not a property of navigation). Selecting is one-way linked to
     * opening a task - opening a task anywhere selects it - but the selection persists
     * while the list is visible, so the highlighted row survives scrolling and editor
     * closes.
     */
    fun selectTask(taskId: Long) {
        _state.update { it.copy(selectedTaskId = taskId) }
    }

    fun setSearchQuery(query: String?) {
        _state.update { it.copy(searchQuery = query?.trim()) }
    }

    /**
     * Enters or leaves pick-parent mode. While active, task search excludes
     * [taskId] and every descendant, computed level-by-level with
     * [TaskDao.getChildren].
     */
    suspend fun setPickParent(taskId: Long?) {
        if (taskId == null) {
            _state.update { it.copy(pickParentFor = null, pickParentExcluded = emptySet()) }
            return
        }
        val excluded = mutableSetOf(taskId)
        var frontier = listOf(taskId)
        while (frontier.isNotEmpty()) {
            val next = taskDao.getChildren(frontier).filterNot(excluded::contains)
            excluded += next
            frontier = next
        }
        _state.update { it.copy(pickParentFor = taskId, pickParentExcluded = excluded) }
    }

    /**
     * The filter the list query actually uses. An active search (non-blank
     * [State.searchQuery]) replaces the selected filter with a search over all
     * tasks; a blank *non-null* query deliberately means "My Tasks".
     *
     * Pick-parent mode is different: the selected filter stays in play and the
     * search runs WITHIN it (see [PickSearchFilter]), so while the edit pane's
     * panel is open, choosing another list in the drawer narrows the pick
     * candidates to that list, and the subtree exclusion applies from the
     * first blank query on - before the user has typed anything - so a task
     * can never be chosen as its own ancestor.
     *
     * Callers that don't want search semantics must pass `null`. The drawer's
     * raw query string is `""`-initialised, so the UI wiring has to normalise
     * it with `ifBlank { null }` before it reaches [setSearchQuery] - passing
     * the raw blank string through permanently masks the selected filter with
     * My Tasks and makes every list/tag/filter selection a no-op (regression
     * introduced by the drawer search wiring, upstream PR #4803).
     */
    internal fun queryFilterFor(queriedState: State): Filter = when {
        queriedState.pickParentFor != null ->
            createPickSearchFilter(
                queriedState.filter,
                queriedState.searchQuery.orEmpty(),
                queriedState.pickParentExcluded,
            )
        queriedState.searchQuery == null -> queriedState.filter
        queriedState.searchQuery.isBlank() -> MyTasksFilter(title = "My Tasks")
        else -> createSearchFilter(queriedState.searchQuery, queriedState.pickParentExcluded)
    }

    fun invalidate() {
        _state.update { it.copy(now = currentTimeMillis()) }
    }

    suspend fun getTasksToClear(): List<Long> {
        val filter = _state.value.filter
        val completed = taskDao
            .completedTasksToClear(queryPreferences(filter), filter)
            .map(Task::id)
            .toMutableList()
        completed.removeAll(deletionDao.hasRecurringAncestors(completed))
        return completed
    }

    // Split-screen auto-manual-sort (Alex tweak 2026-11-29): cross-pane dragging
    // only makes sense with the manual ("My order") sort, but flipping each list's
    // stored sort would leave every list in manual sort after split ends. The force
    // is a runtime override of the query preferences for supported filters: it
    // reorders the visible query and lights up the drag affordances, and simply
    // disappears when split deactivates — nothing is persisted, nothing to restore.
    private val forceManualSort = MutableStateFlow(false)

    fun setForceManualSort(enable: Boolean) {
        if (forceManualSort.value != enable) {
            forceManualSort.value = enable
            invalidate()
        }
    }

    fun queryPreferences(filter: Filter): QueryPreferences =
        (
            if (_perListSortEnabled.value) {
                FilterPreferences(queryPreferences, tasksPreferences, filter.key())
            } else {
                queryPreferences
            }
        ).let { prefs ->
            if (forceManualSort.value && filter.supportsManualSort()) {
                object : QueryPreferences by prefs {
                    override var isManualSort: Boolean
                        get() = true
                        set(value) { prefs.isManualSort = value }
                }
            } else {
                prefs
            }
        }

    fun onCompleteTask(taskContainer: TaskContainer, newState: Boolean) {
        viewModelScope.launch {
            taskCompleter.setComplete(taskContainer.task, newState)
        }
    }

    fun toggleSubtasks(taskId: Long, collapsed: Boolean) {
        viewModelScope.launch {
            taskSaver.setCollapsed(taskId, collapsed)
        }
    }

    // Bulk fold (top-bar control): applies to the rows the current query shows,
    // using the same query-preference resolution as the list fetch itself, so the
    // fold matches what is on screen. Collapse-all/expand-all are one-off actions,
    // not modes — the per-row fold states written here are the same states the
    // row chevrons write, so subsequent manual folding behaves exactly as before.
    fun collapseAllSubtasks() = setAllSubtasksCollapsed(collapsed = true)

    fun expandAllSubtasks() = setAllSubtasksCollapsed(collapsed = false)

    private fun setAllSubtasksCollapsed(collapsed: Boolean) {
        viewModelScope.launch {
            val filter = queryFilterFor(_state.value)
            taskSaver.setCollapsed(queryPreferences(filter), filter, collapsed)
        }
    }

    /** Expand branches up to one-based [level], folding anything deeper. */
    fun expandSubtasksToLevel(level: Int) {
        viewModelScope.launch {
            val filter = queryFilterFor(_state.value)
            taskSaver.setCollapsedToLevel(queryPreferences(filter), filter, level)
        }
    }

    suspend fun markDeleted(tasks: List<Long>): List<Task> =
        taskDeleter.markDeleted(tasks)

    fun clearCollapsed() {
        _state.update {
            it.copy(collapsed = setOf(SectionedDataSource.HEADER_COMPLETED))
        }
    }

    fun toggleCollapsed(group: Long) {
        _state.update {
            it.copy(
                collapsed = if (it.collapsed.contains(group)) {
                    it.collapsed.minus(group)
                } else {
                    it.collapsed.plus(group)
                }
            )
        }
    }

    init {
        refreshFlow
            .onEach { invalidate() }
            .launchIn(viewModelScope)

        tasksPreferences
            .flow(TasksPreferences.syncSource, SyncSource.NONE.name)
            .map { SyncSource.fromString(it).showIndicator }
            .distinctUntilChanged()
            .onEach { syncOngoing -> _state.update { it.copy(syncOngoing = syncOngoing) } }
            .launchIn(viewModelScope)

        // Live per-list sorting gate: the desktop settings pane writes this
        // preference while this long-lived VM is running, so pick it up and
        // re-query instead of keeping the construction-time value. The value
        // only changes when the preference changes (distinctUntilChanged), so
        // steady state incurs no extra work. Android never writes this key,
        // making this collection a no-op there.
        tasksPreferences
            .flow(TasksPreferences.taskListPerListSort, isPerListSortEnabled)
            .distinctUntilChanged()
            .onEach { enabled ->
                if (enabled != _perListSortEnabled.value) {
                    _perListSortEnabled.value = enabled
                    invalidate()
                }
            }
            .launchIn(viewModelScope)

        // Date display flags change the formatting of already-formatted headers;
        // re-run the query so the prefetched header strings are rebuilt.
        combine(
            org.tasks.kmp.org.tasks.time.DateFormatPreferences.timeBlindLabels,
            org.tasks.kmp.org.tasks.time.DateFormatPreferences.alwaysDisplayFullDate,
        ) { timeBlind, fullDate -> timeBlind to fullDate }
            .distinctUntilChanged()
            .onEach { invalidate() }
            .launchIn(viewModelScope)

        _state
            // Only fields the query and sectioning read may trigger a refetch. Deriving the
            // pipeline's input from the whole State meant that unrelated updates - flipping the
            // sync indicator, changing the selected row - re-ran the full query and rebuilt the
            // entire list (pattern ported from upstream tasks/tasks#4533).
            .map { QueryKey(it.filter, it.now, it.searchQuery, it.pickParentFor, it.pickParentExcluded, it.collapsed) }
            .distinctUntilChanged()
            .throttleLatest(333)
            .map { _state.value }
            .map { queriedState ->
                val filter = queryFilterFor(queriedState)
                val prefs = queryPreferences(filter)
                Triple(taskDao.fetchTasks(getQuery(prefs, filter)), prefs, queriedState)
            }
            .onEach { (tasks, prefs, queriedState) ->
                val dataSource = SectionedDataSource(
                    tasks = tasks,
                    disableHeaders = queriedState.filter.disableHeaders()
                            || (queriedState.filter.supportsManualSort() && prefs.isManualSort)
                            || (queriedState.filter is AstridOrderingFilter && prefs.isAstridSort),
                    groupMode = prefs.groupMode,
                    subtaskMode = prefs.subtaskMode,
                    collapsed = queriedState.collapsed,
                    completedAtBottom = prefs.completedTasksAtBottom,
                )
                if (queriedState.filter.supportsSorting()) {
                    val dateFormatter = DateFormatter.create(is24HourFormat = false)
                    dataSource.formatHeaders { value ->
                        try {
                            headerFormatter.headerString(value, prefs.groupMode, dateFormatter)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            log.e(e) {
                                "Failed to format header $value (groupMode=${prefs.groupMode})"
                            }
                            null
                        }
                    }
                }
                _state.update {
                    if (it.filter == queriedState.filter &&
                        it.searchQuery == queriedState.searchQuery &&
                        it.collapsed == queriedState.collapsed
                    ) {
                        it.copy(tasks = TasksResults.Results(dataSource))
                    } else {
                        it
                    }
                }
            }
            .flowOn(Dispatchers.Default)
            .launchIn(viewModelScope)
    }

    companion object {
        private val log = Logger.withTag("TaskListViewModel")
    }
}
