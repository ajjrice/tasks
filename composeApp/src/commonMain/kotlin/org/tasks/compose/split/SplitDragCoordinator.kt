package org.tasks.compose.split

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset

/**
 * Cross-pane drag coordination for split-screen lists (SPEC-split-screen-lists.md P2/P2.1).
 *
 * The reorderable library owns the drag gesture *inside the source pane* and reports no
 * pointer on release, so the coordinator is fed from the source list's non-consuming
 * pointer observer: every pressed event converts the pointer to window coordinates and
 * [updateDrag] hit-tests the OTHER registered panes. A release with a live cross target
 * suppresses the source pane's intra-list commit and calls the target pane's
 * [PaneHandle.onDropHere] instead; a release back over the source pane falls through to
 * the unchanged intra-list reorder/reparent path.
 *
 * All drop *decisions* (which pane, which row, insertion index) resolve here, in window
 * space, so the N×N target selection is one loop and unit-testable without Compose.
 *
 * P2.1 live preview: while a cross target is live, the TARGET pane renders a ghost row
 * inserted at [SplitDropTarget.insertIndex] (pushing rows below it down), and the SOURCE
 * pane hides the dragged row while [dropTarget] is non-null (pointer over another pane).
 * The ghost title/height stand in for the task; on release the real move commits and the
 * data reload replaces the ghost with the row.
 */
class SplitDragCoordinator {

    /**
     * A pane's participation, registered by its task list. [hitTest] receives a window
     * position and returns a drop hit when the position falls inside this pane's list
     * (a row -> that row becomes the new parent; empty space -> the list root, 0L), or
     * null when the position is outside the pane. [onDropHere] fires only on release.
     */
    class PaneHandle(
        val hitTest: (Offset /*window*/) -> PaneDropHit?,
        val acceptsDrops: () -> Boolean,
        val onDropHere: (taskId: Long, parentTaskId: Long) -> Unit,
    )

    /**
     * A cross-pane drop hit. [parentTaskId] is the row the pointer is over (0L for the
     * list root); [insertIndex] is where the ghost row joins this pane's display list
     * (-1 when the pane gave no insertion geometry), [ghostIndent] the indent level the
     * ghost renders at.
     */
    data class PaneDropHit(
        val parentTaskId: Long,
        val insertIndex: Int = -1,
        val ghostIndent: Int = 0,
    )

    /** The live cross-pane target, observed by the target pane's ghost insertion. */
    data class SplitDropTarget(
        val paneIndex: Int,
        val parentTaskId: Long,
        val insertIndex: Int = -1,
        val ghostIndent: Int = 0,
    )

    private val panes = mutableMapOf<Int, PaneHandle>()

    var dropTarget by mutableStateOf<SplitDropTarget?>(null)
        private set

    /** Title of the task being dragged; the target pane's ghost row shows it. */
    var sourceTaskTitle by mutableStateOf("")
        private set

    /** Whether a cross-pane drag is in flight at all (any pane). */
    var dragging by mutableStateOf(false)
        private set

    private var sourcePaneIndex = -1
    private var sourceTaskId = 0L

    /** Called from composition on every recomposition; the handle's lambdas read
     * rememberUpdatedState mirrors internally, so a re-put is the whole update story. */
    fun updatePane(paneIndex: Int, handle: PaneHandle) {
        panes[paneIndex] = handle
    }

    fun unregisterPane(paneIndex: Int) {
        panes.remove(paneIndex)
        // A pane leaving composition mid-drag cancels the drag (or its pending target)
        // rather than routing a drop to a vanished list.
        if (paneIndex == sourcePaneIndex || dropTarget?.paneIndex == paneIndex) {
            dropTarget = null
            sourcePaneIndex = -1
            sourceTaskId = 0L
            dragging = false
            sourceTaskTitle = ""
        }
    }

    fun beginDrag(paneIndex: Int, taskId: Long, taskTitle: String = "") {
        sourcePaneIndex = paneIndex
        sourceTaskId = taskId
        sourceTaskTitle = taskTitle
        lastPointer = null
        dragging = true
        dropTarget = null
    }

    /** Feed the pointer in window coordinates; resolves (or clears) the cross target. */
    fun updateDrag(pointerInWindow: Offset) {
        lastPointer = pointerInWindow
        dropTarget = resolveTarget(pointerInWindow)
    }

    /** Last pointer fed to [updateDrag]; [endDrag] revalidates the target against it. */
    private var lastPointer: Offset? = null

    /**
     * Finish the drag. Returns true when the drop went to another pane (the source must
     * then skip its intra-list commit); fires the target's [PaneHandle.onDropHere].
     *
     * The target is REVALIDATED against the last known pointer before the move is
     * committed: the armed [dropTarget] may be stale (touch pointers jitter across the
     * pane boundary on the final event before the up, and the observer only samples
     * pressed events). A release that is no longer over the target pane falls through
     * to the source pane's ordinary reorder/reparent path instead of performing a
     * cross-list move the user never finished — the same-column release is never a
     * cross move, and never a cancel either.
     */
    fun endDrag(): Boolean {
        val target = dropTarget
        val pointer = lastPointer
        lastPointer = null
        val stillOverTarget = target != null && pointer != null &&
            panes[target.paneIndex]?.hitTest(pointer) != null
        dropTarget = null
        sourcePaneIndex = -1
        dragging = false
        sourceTaskTitle = ""
        val taskId = sourceTaskId
        sourceTaskId = 0L
        if (target != null && stillOverTarget && taskId != 0L) {
            panes[target.paneIndex]?.onDropHere?.invoke(taskId, target.parentTaskId)
            return true
        }
        return false
    }

    /**
     * Abandon the in-flight drag without a drop (Escape-cancel): clears the pending
     * target and ghost and fires no [PaneHandle.onDropHere]. The source pane's
     * display-order restore is that pane's own business; this ends the cross-pane
     * session only.
     */
    fun cancelDrag() {
        dropTarget = null
        lastPointer = null
        sourcePaneIndex = -1
        sourceTaskId = 0L
        dragging = false
        sourceTaskTitle = ""
    }

    /** Visible for tests: the pane selection loop over the registered handles. */
    internal fun resolveTarget(pointerInWindow: Offset): SplitDropTarget? {
        for ((index, handle) in panes) {
            if (index == sourcePaneIndex) continue
            if (!handle.acceptsDrops()) continue
            val hit = handle.hitTest(pointerInWindow) ?: continue
            return SplitDropTarget(index, hit.parentTaskId, hit.insertIndex, hit.ghostIndent)
        }
        return null
    }

    // Test seams (the map is private by design; tests inject registrations).
    internal fun panesForTest(): Map<Int, PaneHandle> = panes
}
