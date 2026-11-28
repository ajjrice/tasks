package org.tasks.compose.split

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect

/**
 * Cross-pane drag coordination for split-screen lists (SPEC-split-screen-lists.md P2).
 *
 * The reorderable library owns the drag gesture *inside the source pane* and reports no
 * pointer on release, so the coordinator is fed from the source list's non-consuming
 * pointer observer: every pressed event converts the pointer to window coordinates and
 * [updateDrag] hit-tests the OTHER registered panes. A release with a live cross target
 * suppresses the source pane's intra-list commit and calls the target pane's
 * [PaneHandle.onDropHere] instead; a release back over the source pane falls through to
 * the unchanged intra-list reorder/reparent path.
 *
 * All drop *decisions* (which pane, which row, band geometry) resolve here, in window
 * space, so the N×N target selection is one loop and unit-testable without Compose.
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
     * list root); [bandLocal] is the highlight band in the TARGET pane's own list
     * coordinates, so the target renders it without further conversion.
     */
    data class PaneDropHit(val parentTaskId: Long, val bandLocal: Rect)

    /** The live cross-pane target, observed by the target pane's band overlay. */
    data class SplitDropTarget(val paneIndex: Int, val parentTaskId: Long, val bandLocal: Rect)

    private val panes = mutableMapOf<Int, PaneHandle>()

    var dropTarget by mutableStateOf<SplitDropTarget?>(null)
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
        }
    }

    fun beginDrag(paneIndex: Int, taskId: Long) {
        sourcePaneIndex = paneIndex
        sourceTaskId = taskId
        dropTarget = null
    }

    /** Feed the pointer in window coordinates; resolves (or clears) the cross target. */
    fun updateDrag(pointerInWindow: Offset) {
        dropTarget = resolveTarget(pointerInWindow)
    }

    /**
     * Finish the drag. Returns true when the drop went to another pane (the source must
     * then skip its intra-list commit); fires the target's [PaneHandle.onDropHere].
     */
    fun endDrag(): Boolean {
        val target = dropTarget
        dropTarget = null
        sourcePaneIndex = -1
        val taskId = sourceTaskId
        sourceTaskId = 0L
        if (target != null && taskId != 0L) {
            panes[target.paneIndex]?.onDropHere?.invoke(taskId, target.parentTaskId)
            return true
        }
        return false
    }

    /** Visible for tests: the pane selection loop over the registered handles. */
    internal fun resolveTarget(pointerInWindow: Offset): SplitDropTarget? {
        for ((index, handle) in panes) {
            if (index == sourcePaneIndex) continue
            if (!handle.acceptsDrops()) continue
            val hit = handle.hitTest(pointerInWindow) ?: continue
            return SplitDropTarget(index, hit.parentTaskId, hit.bandLocal)
        }
        return null
    }

    // Test seams (the map is private by design; tests inject registrations).
    internal fun panesForTest(): Map<Int, PaneHandle> = panes
}
