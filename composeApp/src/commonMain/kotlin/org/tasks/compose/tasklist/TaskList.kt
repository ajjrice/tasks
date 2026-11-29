package org.tasks.compose.tasklist

import org.tasks.themes.TasksIcons
import org.tasks.compose.components.SymbolIcon
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import org.koin.compose.koinInject
import org.tasks.preferences.TasksPreferences
import org.tasks.extensions.isDesktop
import sh.calvin.reorderable.DragGestureDetector
import org.tasks.viewmodel.TaskListPreferencesViewModel
import org.tasks.compose.chips.ChipDataProvider
import org.tasks.compose.rememberDateFormatter
import org.tasks.compose.tasklist.RowState
import org.tasks.compose.tasklist.TaskRow
import org.tasks.compose.tasklist.rowState
import org.tasks.data.INDENT_STEP_DP
import org.tasks.data.SubtaskTreeRegistry
import org.tasks.data.TaskContainer
import org.tasks.data.deletions
import org.tasks.data.subtaskKey
import org.tasks.filters.Filter
import org.tasks.filters.key
import org.tasks.tasklist.SectionedDataSource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * Live debug overlay for the drag-to-reparent pipeline: pointer X vs grab X and the
 * half-step threshold, the indent/outdent decision, the drag state, the computed
 * reparent target and the live display order. Delete with the chip.
 */

@Composable
internal fun TaskList(
    tasks: SectionedDataSource,
    filter: Filter,
    chipDataProvider: ChipDataProvider,
    listState: LazyListState = rememberLazyListState(),
    topPadding: Dp = 0.dp,
    selectedTaskId: Long? = null,
    dragEnabled: Boolean = false,
    onTaskDrop: (taskId: Long, dropIndex: Int) -> Unit = { _, _ -> },
    onTaskReparent: (taskId: Long, targetTaskId: Long) -> Unit = { _, _ -> },
    onTaskOutdent: (taskId: Long, dropIndex: Int) -> Unit = { _, _ -> },
    bottomPadding: Dp = 88.dp,
    onTaskClick: (TaskContainer) -> Unit,
    onCompleteTask: (TaskContainer, Boolean) -> Unit,
    onToggleGroup: (Long) -> Unit = {},
    onToggleSubtasks: (Long, Boolean) -> Unit = { _, _ -> },
    onFilterClick: (Filter) -> Unit = {},
    is24Hour: Boolean = false,
    // The move-into panel's picked destination row, highlighted while the
    // panel is open. Null outside that flow, so rows render exactly as before.
    highlightedTaskId: Long? = null,
    // ===== Split-screen cross-pane drag (SPEC-split-screen-lists.md P2) =====
    // Null keeps the single-list behavior verbatim (every existing call site and test).
    // When set, this pane registers hit-testing with the shared coordinator, feeds it
    // the pointer during a source-side drag, and suppresses its own intra-list commit
    // when the release lands on a different pane (the coordinator routes the drop).
    splitDragCoordinator: org.tasks.compose.split.SplitDragCoordinator? = null,
    splitPaneIndex: Int = 0,
    // Whether a drop landing here would commit (target filter is a real list); false
    // makes this pane a non-target (no highlight, no drop routing).
    splitAcceptsDrops: Boolean = false,
    // Fires on the TARGET pane when a drag from another pane releases over it:
    // (dragged task id, new parent task id or 0L for the list root).
    onSplitDropHere: (taskId: Long, parentTaskId: Long) -> Unit = { _, _ -> },
) {
    val dateFormatter = rememberDateFormatter(is24Hour)
    val subtaskTrees = koinInject<SubtaskTreeRegistry>()
    val deletions by remember(subtaskTrees) { subtaskTrees.deletions }
        .collectAsState(initial = emptyMap())
    // Live font size / row spacing from the "Task list options" pane. The
    // pane writes these while the list is on screen, so collect the DataStore
    // flow instead of reading once (same pattern as the per-list sort gate).
    val tasksPreferences = koinInject<TasksPreferences>()
    val fontSize by tasksPreferences
        .flow(TasksPreferences.taskListFontSize, TaskListPreferencesViewModel.DEFAULT_FONT_SIZE)
        .distinctUntilChanged()
        .collectAsState(initial = TaskListPreferencesViewModel.DEFAULT_FONT_SIZE)
    val rowSpacing by tasksPreferences
        .flow(TasksPreferences.taskListRowSpacing, TaskListPreferencesViewModel.DEFAULT_ROW_SPACING)
        .distinctUntilChanged()
        .collectAsState(initial = TaskListPreferencesViewModel.DEFAULT_ROW_SPACING)
    val showFullTitle by tasksPreferences
        .flow(TasksPreferences.taskListShowFullTitle, false)
        .distinctUntilChanged()
        .collectAsState(initial = false)
    val chipAppearance by tasksPreferences
        .flow(
            TasksPreferences.taskListChipAppearance,
            TaskListPreferencesViewModel.CHIP_APPEARANCE_TEXT_AND_ICON,
        )
        .distinctUntilChanged()
        .collectAsState(initial = TaskListPreferencesViewModel.CHIP_APPEARANCE_TEXT_AND_ICON)
    val subtaskChips by tasksPreferences
        .flow(TasksPreferences.taskListSubtaskChips, true)
        .distinctUntilChanged()
        .collectAsState(initial = true)
    val startDateChips by tasksPreferences
        .flow(TasksPreferences.taskListStartDateChips, true)
        .distinctUntilChanged()
        .collectAsState(initial = true)
    val placeChips by tasksPreferences
        .flow(TasksPreferences.taskListPlaceChips, true)
        .distinctUntilChanged()
        .collectAsState(initial = true)
    val listChips by tasksPreferences
        .flow(TasksPreferences.taskListListChips, true)
        .distinctUntilChanged()
        .collectAsState(initial = true)
    val tagChips by tasksPreferences
        .flow(TasksPreferences.taskListTagChips, true)
        .distinctUntilChanged()
        .collectAsState(initial = true)
    val showDescription by tasksPreferences
        .flow(TasksPreferences.taskListShowDescription, true)
        .distinctUntilChanged()
        .collectAsState(initial = true)
    val showFullDescription by tasksPreferences
        .flow(TasksPreferences.taskListShowFullDescription, false)
        .distinctUntilChanged()
        .collectAsState(initial = false)
    val rowStyle = remember(
        fontSize, rowSpacing, showFullTitle,
        chipAppearance, subtaskChips, startDateChips, placeChips, listChips, tagChips,
        showDescription, showFullDescription,
    ) {
        TaskRowStyle(
            titleFontSizeSp = fontSize,
            rowSpacingDp = rowSpacing,
            showFullTitle = showFullTitle,
            chipAppearance = chipAppearance,
            subtaskChips = subtaskChips,
            startDateChips = startDateChips,
            placeChips = placeChips,
            listChips = listChips,
            tagChips = tagChips,
            showDescription = showDescription,
            showFullDescription = showFullDescription,
        )
    }
    val expandedDescriptions = remember { mutableStateMapOf<String, Boolean>() }

    // Display order of section indices. The sh.calvin reorderable library mutates it
    // live while a drag is in flight (that mutation is what the LazyColumn animates);
    // it is rebuilt whenever the underlying data changes, so a drop that the planner
    // rejects simply settles back to the data's order on the next reload.
    var display by remember(tasks) { mutableStateOf((0 until tasks.size).toList()) }
    fun keyOf(sectionIndex: Int): Any =
        if (tasks.isHeader(sectionIndex)) -sectionIndex.toLong() else tasks.getItem(sectionIndex).id

    // Drag-to-reparent state, shared across rows: the release decision needs the live
    // display and the pointer position, neither of which any single row owns. The
    // reorderable library reports no pointer on release, so the last pressed position
    // is observed non-consumingly; it is already in the LazyColumn's own space (the
    // pointerInput node), which is the space the row indents below use.
    val density = LocalDensity.current
    var dragTask by remember { mutableStateOf<ReparentDrag?>(null) }

    // Escape-cancel (drag cancel request 2026-11-28): while a manual-sort drag is
    // in flight the chrome's back handler routes Escape through the shared
    // TaskDragControl into requestDragCancel below. Bumping the token aborts the
    // custom gesture detector, which fires the library's cancel path (the library
    // routes end and cancel through the same onDragStopped); the stop handler then
    // sees dragCancelled and restores the pre-drag display order instead of
    // committing the drop - the library's stop animation glides the row back into
    // its original slot.
    val dragControl = LocalTaskDragControl.current
    val dragCancelRequests = remember { kotlinx.coroutines.flow.MutableStateFlow(0L) }
    val dragGestureBase = LocalTaskDragGestureBase.current
    // Touch screens arm a drag with a hold (press-and-move loses the race to the
    // list's own scroll gesture); desktop keeps the mouse press-and-move contract.
    // Read the test seam in the composable body: .current is @Composable-only.
    // Raw library detectors only (desktop hang 2026-11-29): the cancellable wrapper
    // this used to build starved every pointerInput loop after the first completed
    // drag - see CancellableDragGestureDetector.kt for the post-mortem. Escape-cancel
    // rides the release path: requestDragCancel below sets the flag the
    // onDragStopped handler branches on, so the drop is never committed and the
    // pre-drag order is restored when the pointer is released.
    val dragGestureDetector = dragGestureBase
        ?: if (isDesktop) DragGestureDetector.Press else DragGestureDetector.LongPress
    var dragCancelled by remember { mutableStateOf(false) }
    var displayAtDragStart by remember { mutableStateOf(display) }
    val requestDragCancel = remember(dragCancelRequests) {
        {
            dragCancelled = true
            dragCancelRequests.value += 1
        }
    }
    androidx.compose.runtime.DisposableEffect(requestDragCancel) {
        onDispose { dragControl?.end(requestDragCancel) }
    }

    // --- Split cross-pane drag wiring (no-ops while splitDragCoordinator == null) ---
    // Layout coordinates of the LazyColumn: the pointer observer's positions live in
    // this node's space, so localToWindow here is the one true conversion to the
    // window space the coordinator hit-tests in.
    val listCoordinates = remember {
        mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null)
    }
    val splitAccepts by rememberUpdatedState(splitAcceptsDrops)
    val splitDropHere by rememberUpdatedState(onSplitDropHere)
    // Oscillation guard for the live ghost: once the ghost is inserted it occupies the
    // pointer position (rows below it shifted down under the cursor), so a naive
    // re-hit-test would flip targets every frame. While the pointer rests ON the ghost
    // we hold the last hit instead of recomputing.
    val lastSplitHit = remember {
        mutableStateOf<org.tasks.compose.split.SplitDragCoordinator.PaneDropHit?>(null)
    }
    val coordinator = splitDragCoordinator
    if (coordinator != null) {
        // Holder pattern (same reasoning as dragStartedRef below): the coordinator may
        // call back from another pane's pointer loop, so the handle must read the
        // freshest state, not a captured composition's.
        coordinator.updatePane(
            splitPaneIndex,
            org.tasks.compose.split.SplitDragCoordinator.PaneHandle(
                acceptsDrops = { splitAccepts },
                onDropHere = { taskId, parentTaskId -> splitDropHere(taskId, parentTaskId) },
                hitTest = { window ->
                    val coords = listCoordinates.value
                    if (coords == null || !coords.isAttached) {
                        null
                    } else {
                        val local = coords.windowToLocal(window)
                        // Horizontal containment (device bug 2026-11-29): windowToLocal
                        // does not clamp, and the row hit-test below is y-only — a
                        // pointer over the NEIGHBOURING pane at the same height used to
                        // count as a hit here, so a drag drifting back out of this pane
                        // never cleared its target (the ghost guard then pinned the
                        // stale hit forever, making the drag feel stuck). A point
                        // outside the list's viewport width is not in this pane.
                        val viewportWidth = listState.layoutInfo.viewportSize.width
                        if (local.x < 0f || local.x > viewportWidth) {
                            null
                        } else {
                        val overGhost = listState.layoutInfo.visibleItemsInfo.any {
                            it.key == SPLIT_GHOST_KEY &&
                                local.y >= it.offset && local.y < it.offset + it.size
                        }
                        if (overGhost) {
                            lastSplitHit.value
                        } else {
                            hitTestSplitDrop(
                                listState,
                                local,
                                displayKeys = display.map { keyOf(it) as Long },
                                indentOf = { id ->
                                    val si = display.firstOrNull { keyOf(it) == id }
                                    if (si != null) tasks.getItem(si).indent else 0
                                },
                            )?.also { lastSplitHit.value = it }
                        }
                        }
                    }
                },
            ),
        )
        androidx.compose.runtime.DisposableEffect(coordinator, splitPaneIndex) {
            onDispose { coordinator.unregisterPane(splitPaneIndex) }
        }
    }
    val splitDropTarget = coordinator?.dropTarget
        ?.takeIf { it.paneIndex == splitPaneIndex }
    var pointerX by remember { mutableFloatStateOf(Float.NaN) }
    var dragStartPointerX by remember { mutableFloatStateOf(Float.NaN) }
    // The live indent indicator level while dragging: +1 (will become a
    // subtask), -1 (will outdent), 0 (sibling reorder). Drives the dragged row's
    // horizontal shift; the release decision commits the same level via the same
    // half-step threshold (isIndented/isOutdented).
    var dragIndentLevel by remember { mutableIntStateOf(0) }

    // The reorderable library's draggable modifier captures the drag callbacks in a
    // pointer-input scope that is NOT re-run on recomposition (verified in the
    // library bytecode: the callback is a final field of the captured lambda), so a
    // callback created in an earlier composition keeps reading that composition's
    // `tasks` forever. After a commit replaces the data source, a row that has not
    // moved position keeps its stale callback - the drop decision then sees the
    // pre-commit task (stale indent) and no-ops. The fix is the standard holder
    // pattern: the library gets a stable wrapper, the holder is re-assigned on every
    // recomposition, and `tasksRef` always reads the current data source.
    val tasksRef by rememberUpdatedState(tasks)

    /** Half an indent step in list pixels: the fixed half-step threshold of the native app's drag commit. */
    val indentStepPx = with(density) { (INDENT_STEP_DP / 2).dp.toPx() }

    /**
     * Whether the pointer has travelled more than half an indent step to the right of
     * where the drag started. A drag with no horizontal travel is a plain sibling
     * reorder regardless of the vertical drop point (the native app's two-item case);
     * only an indented drag can turn the task into a subtask. The delta is measured
     * from the grab point, not against the row's indent edge, because the drag handle
     * sits to the right of the edge: a straight-down drag from the handle must stay a
     * sibling reorder.
     */
    fun isIndented(pointerX: Float): Boolean =
        !pointerX.isNaN() &&
            !dragStartPointerX.isNaN() &&
            pointerX - dragStartPointerX > indentStepPx

    /**
     * Whether the pointer has travelled more than half an indent step to the left of
     * where the drag started - the outdent gesture. Only meaningful for tasks that
     * already have a parent; releasing an outdented drag moves the task one indent
     * level shallower at the settled position.
     */
    fun isOutdented(pointerX: Float): Boolean =
        !pointerX.isNaN() &&
            !dragStartPointerX.isNaN() &&
            dragStartPointerX - pointerX > indentStepPx

    /**
     * The task that would become the new parent if the drag were released now, with
     * the live display settling the task onto row [dropIndex], or null for a plain
     * sibling settle. The horizontal test gates on [isIndented]; the parent is the
     * native `findParentIndex` nearest shallower-or-equal row above the settled
     * position ([reparentTargetForDrop]).
     */
    fun reparentTarget(task: TaskContainer, dropIndex: Int): Long? {
        if (!isIndented(pointerX)) return null
        return tasksRef.reparentTargetForDrop(deletions, task.id, dropIndex)
    }

    val reorderableState = rememberReorderableLazyListState(listState) { from, to ->
        // Cross-pane freeze (Alex redesign 2026-11-29): while this pane's drag has a
        // live target in ANOTHER pane (dropTarget resolves only for other panes), the
        // source display freezes. The dragged row stays at its original position,
        // greyed out, instead of an empty placeholder chasing the pointer's Y across
        // the split; drifting back over this pane resumes intra-list reordering from
        // the untouched starting order.
        if (coordinator?.dropTarget != null) return@rememberReorderableLazyListState
        // from/to keys are the LazyColumn item keys (stable across header offsets),
        // so the data list is located by key, exactly as the library's demo does.
        val d = display.toMutableList()
        val fromIndex = d.indexOfFirst { keyOf(it) == from.key }
        val toIndex = d.indexOfFirst { keyOf(it) == to.key }
        if (fromIndex in 0 until d.size && toIndex in 0 until d.size && fromIndex != toIndex) {
            d.add(toIndex, d.removeAt(fromIndex))
            display = d
        }
    }

    Box {
        LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { listCoordinates.value = it }
            .pointerInput(splitPaneIndex, coordinator) {
                awaitPointerEventScope {
                    while (true) {
                        // Non-consuming observation: the reorderable library owns the
                        // gesture; here the pointer is only tracked for the drop-zone
                        // decision and the live "into" indicator.
                        // Main (default) pass: pumping the Initial pass from this
                        // observer breaks the reorderable library's drag tracking
                        // (mid-drag moves stop driving the indent logic —
                        // DragReorderUiTest regresses), so the release position is only
                        // sampled best-effort here; the coordinator revalidates its
                        // target at endDrag regardless, and the watchdog below covers
                        // releases that never arrive at all.
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        val change = event.changes.firstOrNull() ?: continue
                        // Touch dead-drag watchdog: a gesture whose up never arrived
                        // (touch releases can be swallowed at pane boundaries) leaves
                        // the library mid-drag with a frozen ghost/lifted row and this
                        // pane still holding a live dragTask. Any NEW press while the
                        // coordinator still believes a drag is in flight can only be
                        // that stale session — recover it as a cancel (pre-drag order
                        // restored, ghost withdrawn, no move) before handling the press.
                        if (event.type == PointerEventType.Press &&
                            event.changes.size == 1 &&
                            coordinator != null && coordinator.dragging
                        ) {
                            if (dragTask != null) {
                                dragCancelled = false
                                display = displayAtDragStart
                                dragTask = null
                                dragControl?.end(requestDragCancel)
                                lastSplitHit.value = null
                            }
                            coordinator.cancelDrag()
                        }
                        // Cross-pane drag: report the pointer in window space — on the
                        // release too, so endDrag revalidates the target against the
                        // position the finger actually lifted at. Compose's pointer
                        // capture keeps delivering this pane's drag events even after the
                        // pointer travels over the neighbouring pane, which is what makes
                        // the conversion (and the coordinator hit test on the other side)
                        // work.
                        if (coordinator != null && dragTask != null) {
                            listCoordinates.value?.let {
                                val win = it.localToWindow(change.position)
                                if (event.type != PointerEventType.Move) {
                                }
                                coordinator.updateDrag(win)
                            }
                        }
                        if (!change.pressed) continue
                        pointerX = change.position.x
                        val drag = dragTask ?: continue
                        val pos = display.indexOfFirst { sectionIndex ->
                            !tasksRef.isHeader(sectionIndex) &&
                                tasksRef.getItem(sectionIndex).id == drag.taskId
                        }
                        val dragIndent =
                            if (pos in display.indices) tasksRef.getItem(display[pos]).indent else 0
                        // The native app's "into" cue, without its colour: the dragged row's
                        // shift level, from the same half-step threshold the commit uses.
                        val level = when {
                            isIndented(pointerX) -> 1
                            isOutdented(pointerX) && dragIndent > 0 -> -1
                            else -> 0
                        }
                        if (level != dragIndentLevel) dragIndentLevel = level
                    }
                }
            },
        state = listState,
        contentPadding = PaddingValues(
            top = topPadding,
            // Floating toolbar clearance; the caller adds the bottom search bar's height when it
            // is open, since the toolbar is pushed above the search bar.
            bottom = bottomPadding,
        ),
    ) {
        // Live cross-pane insertion preview: while a drag from ANOTHER pane points
        // here, a ghost row occupies the prospective slot in THIS list (real rows
        // below it shift down — the drop lands where the ghost sits, before release).
        val ghostHere = splitDropTarget
        val ghostIdx = if (ghostHere != null && ghostHere.insertIndex >= 0) {
            ghostHere.insertIndex.coerceIn(0, display.size)
        } else {
            -1
        }
        fun renderSection(i: Int): Int =
            if (ghostIdx in 0..<i) display[i - 1] else display[i]
        items(
            count = display.size + if (ghostIdx >= 0) 1 else 0,
            key = { i ->
                if (i == ghostIdx) SPLIT_GHOST_KEY else keyOf(renderSection(i))
            },
        ) { index ->
            if (index == ghostIdx && ghostHere != null) {
                SplitGhostRow(
                    title = coordinator?.sourceTaskTitle.orEmpty(),
                    indent = ghostHere.ghostIndent,
                )
                return@items
            }
            val sectionIndex = renderSection(index)
            if (tasks.isHeader(sectionIndex)) {
                val section = tasks.getSection(sectionIndex)
                SectionHeader(
                    header = if (filter.supportsSorting()) section.header else null,
                    collapsed = section.collapsed,
                    onToggle = { onToggleGroup(section.value) },
                )
                return@items
            }
            val task = tasks.getItem(sectionIndex)
            val state = rowState(deletions, task)
            if (state == RowState.Hidden) {
                return@items
            }
            if (!dragEnabled) {
                TaskRow(
                    task = task,
                    selected = selectedTaskId == task.id,
                    doomed = state == RowState.Doomed,
                    filter = filter,
                    groupMode = tasks.groupMode,
                    chipDataProvider = chipDataProvider,
                    style = rowStyle,
                    is24Hour = is24Hour,
                    dateFormatter = dateFormatter,
                    onClick = { onTaskClick(task) },
                    onToggleComplete = { onCompleteTask(task, !task.isCompleted) },
                    onToggleSubtasks = { onToggleSubtasks(task.id, !task.isCollapsed) },
                    onFilterClick = onFilterClick,
                    highlighted = highlightedTaskId != null && task.id == highlightedTaskId,
                    descriptionExpanded = expandedDescriptions[subtaskKey(task.id, task.task.remoteId)]
                            ?: rowStyle.showFullDescription,
                    onToggleDescriptionExpanded = {
                        val key = subtaskKey(task.id, task.task.remoteId)
                        expandedDescriptions[key] = !(expandedDescriptions[key] ?: rowStyle.showFullDescription)
                    },
                )
                return@items
            }
            // Manual-sort drag: the reorderable library owns the gesture, the live
            // reordering and the animation; on release we report the row the task
            // settled on and the caller commits it through the planner + shared
            // CalDAV path. Section/parent/subtree legality is enforced there.
            ReorderableItem(reorderableState, task.id) { isDragging ->
                val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp)
                // Live indent indicator: while the pointer is past the half-step
                // threshold, the dragged row shifts one indent step toward its drop
                // level (the native app's "about to become a subtask" cue; there is
                // no colour highlight). Implemented as animated start padding so the
                // row genuinely indents (handle and content shift together). The
                // animated value is only applied while the drag of THIS task is
                // active: on release the commit changes task.indent instantly, so
                // letting the animation run out afterwards would add a stale
                // negative offset to an already-outdented row (negative padding).
                val dragIndentOffset by animateDpAsState(
                    targetValue = if (isDragging && dragTask?.taskId == task.id) {
                        (dragIndentLevel * INDENT_STEP_DP).dp
                    } else {
                        0.dp
                    },
                    label = "drag-indent",
                )
                // The handle modifier carries the library's gesture; it must be applied
                // to the handle node inside DragHandle (the TaskRow passes its own
                // bare modifier for layout, appended after the gesture). The library
                // captures these callbacks once (pointer-input scope, no recomposition
                // re-run), so the real bodies live in holders that are re-assigned on
                // every recomposition with fresh task/tasks/display values; the
                // wrappers handed to the library read the current holder at call time.
                val dragStartedRef = remember { mutableStateOf<(Any) -> Unit>({ _ -> }) }
                val dragStoppedRef = remember { mutableStateOf<() -> Unit>({}) }
                dragStartedRef.value = { _ ->
                    // The pointer has been observed at every pressed event since
                    // the down; the last value is the grab position the indent
                    // delta is measured from.
                    dragStartPointerX = pointerX
                    dragTask = ReparentDrag(task.id, display.indexOf(sectionIndex))
                    lastSplitHit.value = null
                    // Escape-cancel: snapshot the pre-drag order, arm the cancel
                    // flag, and claim the chrome's drag channel for this drag.
                    displayAtDragStart = display
                    dragCancelled = false
                    dragControl?.begin(requestDragCancel)
                    coordinator?.beginDrag(splitPaneIndex, task.id, task.title.orEmpty())
                }
                dragStoppedRef.value = dragStopped@{
                    dragIndentLevel = 0
                    val drag = dragTask
                    dragTask = null
                    dragControl?.end(requestDragCancel)
                    if (dragCancelled) {
                        // Escape-cancel: no drop, no reparent, no cross-pane move.
                        // Restore the pre-drag order (the row is animated back into
                        // its original slot by the library's stop animation), and
                        // clear the cross-pane ghost plus the pending target.
                        dragCancelled = false
                        display = displayAtDragStart
                        lastSplitHit.value = null
                        coordinator?.cancelDrag()
                        return@dragStopped
                    }
                    // Cross-pane release wins over the intra-list decision: the
                    // coordinator routes the move to the target pane (TaskMover, at the
                    // split scene); the source's visual settle-back happens on the data
                    // reload, exactly like a planner-rejected drop.
                    if (coordinator?.endDrag() == true) {
                        return@dragStopped
                    }
                    // Look the task and its settled position up FRESH from the
                    // current display and data source, keyed by the task id (the
                    // holder makes this run in the current composition's scope even
                    // when the library fires a callback it captured earlier).
                    val pos = if (drag != null) display.indexOfFirst { keyOf(it) == drag.taskId } else -1
                    if (drag != null && pos >= 0) {
                        val freshTask = tasksRef.getItem(display[pos])
                        val target = reparentTarget(freshTask, pos)
                        when {
                            // Indented release (pointer more than half an indent
                            // step right of the grab point): the drop makes the
                            // task a subtask of the nearest shallower-or-equal row
                            // above the settled position, appended to its
                            // children. Legal also in place: a straight horizontal
                            // drag reparents the task in its own slot (the native
                            // app's two-item case). A reparent the planner rejects
                            // (own subtree, cross-calendar) settles back.
                            target != null -> onTaskReparent(freshTask.id, target)
                            // Outdented release (pointer more than half an indent
                            // step left of the grab point): the task moves one
                            // indent level shallower at the settled position.
                            isOutdented(pointerX) && freshTask.indent > 0 ->
                                onTaskOutdent(freshTask.id, pos)
                            // A non-indented, non-outdented release keeps the
                            // settled sibling position, exactly as the plain
                            // reorder path does; a release that settles back on
                            // the same row is a no-op.
                            pos != drag.startPos -> onTaskDrop(freshTask.id, pos)
                        }
                    }
                }
                val handle = Modifier.draggableHandle(
                    onDragStarted = { dragStartedRef.value(it) },
                    onDragStopped = { dragStoppedRef.value() },
                    dragGestureDetector = dragGestureDetector,
                )
                // Cross-pane carry (redesign 2026-11-29): once the pointer rests over
                // ANOTHER pane (dropTarget resolves only for other panes), this row
                // stays at its original position (the onMove freeze above holds the
                // order) and greys out — the home list visibly "holds" the task while
                // the target pane previews the insertion. Drifting back over this pane
                // restores full strength and intra-list dragging continues from here.
                val draggedAway = isDragging && coordinator?.dropTarget != null
                Surface(
                    modifier = Modifier
                        .graphicsLayer { alpha = if (draggedAway) 0.35f else 1f }
                        .then(if (draggedAway) Modifier.testTag(SPLIT_ROW_AWAY_TAG) else Modifier),
                    shadowElevation = if (draggedAway) 0.dp else elevation,
                    color = if (isDragging) {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        Color.Transparent
                    },
                ) {
                    TaskRow(
                        task = task,
                        selected = selectedTaskId == task.id,
                        doomed = state == RowState.Doomed,
                        filter = filter,
                        groupMode = tasks.groupMode,
                        chipDataProvider = chipDataProvider,
                        style = rowStyle,
                        is24Hour = is24Hour,
                        dateFormatter = dateFormatter,
                        onClick = { onTaskClick(task) },
                        onToggleComplete = { onCompleteTask(task, !task.isCompleted) },
                        onToggleSubtasks = { onToggleSubtasks(task.id, !task.isCollapsed) },
                        onFilterClick = onFilterClick,
                        highlighted = highlightedTaskId != null && task.id == highlightedTaskId,
                        descriptionExpanded = expandedDescriptions[subtaskKey(task.id, task.task.remoteId)]
                                ?: rowStyle.showFullDescription,
                        onToggleDescriptionExpanded = {
                            val key = subtaskKey(task.id, task.task.remoteId)
                            expandedDescriptions[key] = !(expandedDescriptions[key] ?: rowStyle.showFullDescription)
                        },
                        dragHandle = { modifier -> DragHandle(handleModifier = handle.then(modifier)) },
                        dragged = isDragging,
                        dragIndentOffset = if (dragTask?.taskId == task.id) {
                            dragIndentOffset
                        } else {
                            0.dp
                        },
                    )
                }
            }
        }
        }
    }
}

/** LazyColumn key of the cross-pane ghost row (no task id can collide with it). */
internal const val SPLIT_GHOST_KEY = Long.MIN_VALUE

/** Test tag on the ghost row rendered in the target pane. */
internal const val SPLIT_GHOST_TAG = "split-ghost-row"

/** Test tag on a source row hidden while the pointer is over another pane. */
internal const val SPLIT_ROW_AWAY_TAG = "split-row-away"

/**
 * The live insertion preview in the target pane (P2.1): a row-height placeholder at the
 * prospective drop slot, carrying the dragged task's title, so the future position is
 * unambiguous BEFORE release. Row-height and real-list geometry (indent, handle/checkbox
 * slots) so rows below genuinely make room; released drops replace it with the real row.
 */
@Composable
private fun SplitGhostRow(title: String, indent: Int) {
    // Same lift treatment as the intra-column dragged row (TaskList's ReorderableItem):
    // elevated surfaceContainerHighest surface, so a cross-pane drop previews exactly
    // like a within-column drag - the title rides in a lifted row and the real rows
    // below shift out of its way.
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(SPLIT_GHOST_TAG),
        shadowElevation = 8.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = (INDENT_STEP_DP * indent).dp)
                .defaultMinSize(minHeight = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // handle + checkbox slots, matching TaskRow's leading metrics
            Spacer(Modifier.width(96.dp))
            Text(
                text = title,
                maxLines = 1,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 16.dp),
            )
        }
    }
}

/**
 * Split cross-pane hit test in one pane's list space: window→local conversion happens
 * at the caller (pane layout coordinates); here the pointer position maps through the
 * lazy list's viewport. A row hit returns that row's task as the prospective parent
 * (item keys are task ids; header keys are non-positive and count as background) plus
 * the ghost insertion geometry: the slot AFTER the parent's whole subtree (matching
 * TaskMover's append-as-last-child), at parent indent + 1. Empty area inside the
 * content region is a list-root drop (parent 0L) appending at the end, indent 0.
 * Null = outside this pane (or above the content start, i.e. the top bar region, which
 * must not read as a drop target).
 */
internal fun hitTestSplitDrop(
    listState: LazyListState,
    local: Offset,
    displayKeys: List<Long> = emptyList(),
    indentOf: (Long) -> Int = { 0 },
): org.tasks.compose.split.SplitDragCoordinator.PaneDropHit? {
    val info = listState.layoutInfo
    val viewport = info.viewportSize
    if (local.x < 0f || local.x > viewport.width || local.y < 0f || local.y > viewport.height) {
        return null
    }
    val item = info.visibleItemsInfo.firstOrNull { local.y >= it.offset && local.y < it.offset + it.size }
    if (item != null) {
        val key = item.key as? Long
        if (key != null && key > 0L) {
            val parentIndex = displayKeys.indexOf(key)
            var insertIndex = -1
            var ghostIndent = 0
            if (parentIndex >= 0) {
                val parentIndent = indentOf(key)
                var j = parentIndex + 1
                while (j < displayKeys.size &&
                    displayKeys[j] > 0L &&
                    indentOf(displayKeys[j]) > parentIndent
                ) {
                    j++
                }
                insertIndex = j
                ghostIndent = parentIndent + 1
            }
            return org.tasks.compose.split.SplitDragCoordinator.PaneDropHit(
                parentTaskId = key,
                insertIndex = insertIndex,
                ghostIndent = ghostIndent,
            )
        }
    }
    // Background zone: below the first content row (so the top-bar band is inert) —
    // a root drop, ghosted at the very end of the list.
    val contentStart = info.visibleItemsInfo.firstOrNull()?.offset ?: 0
    if (local.y < contentStart) {
        return null
    }
    return org.tasks.compose.split.SplitDragCoordinator.PaneDropHit(
        parentTaskId = 0L,
        insertIndex = displayKeys.size,
        ghostIndent = 0,
    )
}

/** The task being dragged and the display position it left from. */
private data class ReparentDrag(val taskId: Long, val startPos: Int)

@Composable
private fun SectionHeader(
    header: String?,
    collapsed: Boolean,
    onToggle: () -> Unit,
) {
    if (header == null) {
        return
    }
    val rotation by animateFloatAsState(
        targetValue = if (collapsed) -180f else 0f,
        animationSpec = if (org.tasks.compose.LocalReduceAnimations.current) snap() else tween(durationMillis = 250),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = header,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        SymbolIcon(
            name = TasksIcons.KEYBOARD_ARROW_DOWN,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .size(24.dp)
                .graphicsLayer { rotationZ = rotation },
        )
    }
}
