package org.tasks.compose.split

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure logic for cross-pane drop routing (SPEC-split-screen-lists.md P2): the pane
 * selection loop, source suppression, accept gating, and the release contract. The
 * geometry (window hit tests) is faked here with fixed bounds; the real coordinate
 * plumbing is exercised by SplitCrossPaneDragTest.
 */
class SplitDragCoordinatorTest {

    private class Recorder {
        var calls = 0
        var taskId: Long? = null
        var parentTaskId: Long? = null
    }

    private fun pane(
        bounds: Rect,
        accepts: Boolean = true,
        recorder: Recorder? = null,
        rowAt: ((Float) -> Long?)? = null,
    ) = SplitDragCoordinator.PaneHandle(
        acceptsDrops = { accepts },
        onDropHere = { id, parent ->
            recorder?.let {
                it.calls++
                it.taskId = id
                it.parentTaskId = parent
            }
        },
        hitTest = { window ->
            if (bounds.contains(window)) {
                val parent = rowAt?.invoke(window.y) ?: 0L
                SplitDragCoordinator.PaneDropHit(parent, insertIndex = 1, ghostIndent = 1)
            } else {
                null
            }
        },
    )

    private val inLeft = Rect(0f, 0f, 100f, 200f)
    private val inRight = Rect(100f, 0f, 200f, 200f)

    @Test
    fun dragOverOtherPaneResolvesItAsTarget() {
        val c = SplitDragCoordinator()
        c.updatePane(0, pane(inLeft))
        c.updatePane(1, pane(inRight))
        c.beginDrag(0, 42L, "Carry me")
        c.updateDrag(Offset(150f, 50f))
        val target = c.dropTarget
        assertEquals(1, target?.paneIndex)
        assertEquals(0L, target?.parentTaskId)
        assertEquals(1, target?.insertIndex)
        assertEquals(1, target?.ghostIndent)
        assertEquals("Carry me", c.sourceTaskTitle)
        assertTrue(c.dragging)
    }

    @Test
    fun endDragClearsTheLiveDragState() {
        val c = SplitDragCoordinator()
        c.updatePane(0, pane(inLeft))
        c.updatePane(1, pane(inRight))
        c.beginDrag(0, 42L, "Carry me")
        c.updateDrag(Offset(150f, 50f))
        c.endDrag()
        assertFalse(c.dragging)
        assertEquals("", c.sourceTaskTitle)
    }

    @Test
    fun cancelDragClearsStateWithoutDropping() {
        val recorder = Recorder()
        val c = SplitDragCoordinator()
        c.updatePane(0, pane(inLeft))
        c.updatePane(1, pane(inRight, recorder = recorder))
        c.beginDrag(0, 42L, "Carry me")
        c.updateDrag(Offset(150f, 50f))
        assertNotNull(c.dropTarget)
        c.cancelDrag()
        assertFalse(c.dragging)
        assertNull(c.dropTarget)
        assertEquals("", c.sourceTaskTitle)
        // The distinguishing contract vs endDrag: a live target must NOT drop.
        assertEquals(0, recorder.calls)
    }

    @Test
    fun cancelDragLeavesTheCoordinatorReusable() {
        val c = SplitDragCoordinator()
        c.updatePane(0, pane(inLeft))
        c.updatePane(1, pane(inRight))
        c.beginDrag(0, 42L)
        c.cancelDrag()
        c.beginDrag(0, 43L, "again")
        c.updateDrag(Offset(150f, 50f))
        assertEquals(1, c.dropTarget?.paneIndex)
        assertTrue(c.dragging)
    }

    @Test
    fun sourcePaneIsNeverTheCrossTarget() {
        val c = SplitDragCoordinator()
        c.updatePane(0, pane(inLeft))
        c.beginDrag(0, 42L)
        c.updateDrag(Offset(50f, 50f))
        assertNull(c.dropTarget)
    }

    @Test
    fun rowHitCarriesTheRowTaskAsProspectiveParent() {
        val c = SplitDragCoordinator()
        c.updatePane(0, pane(inLeft))
        c.updatePane(1, pane(inRight, rowAt = { y -> if (y < 100f) 77L else null }))
        c.beginDrag(0, 42L)
        c.updateDrag(Offset(150f, 50f))
        assertEquals(77L, c.dropTarget?.parentTaskId)
        c.updateDrag(Offset(150f, 150f))
        assertEquals(0L, c.dropTarget?.parentTaskId)
    }

    @Test
    fun refusingPaneIsSkipped() {
        val c = SplitDragCoordinator()
        c.updatePane(0, pane(inLeft))
        c.updatePane(1, pane(inRight, accepts = false))
        c.beginDrag(0, 42L)
        c.updateDrag(Offset(150f, 50f))
        assertNull(c.dropTarget)
    }

    @Test
    fun releaseOverTargetFiresDropOnceAndClears() {
        val c = SplitDragCoordinator()
        val dropped = Recorder()
        c.updatePane(0, pane(inLeft))
        c.updatePane(1, pane(inRight, recorder = dropped))
        c.beginDrag(0, 42L)
        c.updateDrag(Offset(150f, 50f))
        assertTrue(c.endDrag())
        assertEquals(1, dropped.calls)
        assertEquals(42L, dropped.taskId)
        assertEquals(0L, dropped.parentTaskId)
        assertNull(c.dropTarget)
    }

    @Test
    fun releaseWithoutTargetFallsThrough() {
        val c = SplitDragCoordinator()
        val dropped = Recorder()
        c.updatePane(0, pane(inLeft))
        c.updatePane(1, pane(inRight, recorder = dropped))
        c.beginDrag(0, 42L)
        c.updateDrag(Offset(50f, 50f)) // over the source pane
        assertFalse(c.endDrag())
        assertEquals(0, dropped.calls)
    }

    @Test
    fun removingTheTargetPaneCancelsThePendingDrop() {        val c = SplitDragCoordinator()
        val dropped = Recorder()
        c.updatePane(0, pane(inLeft))
        c.updatePane(1, pane(inRight, recorder = dropped))
        c.beginDrag(0, 42L)
        c.updateDrag(Offset(150f, 50f))
        c.unregisterPane(1)
        assertNull(c.dropTarget)
        assertFalse(c.endDrag())
        assertEquals(0, dropped.calls)
    }

    // Touch release contract (bug found on the Android tablet 2026-11-29: a drag armed
    // by long-press drifted over the boundary, the finger lifted back in the SOURCE
    // pane, and the stale target still owned the release — leaving a frozen ghost).

    @Test
    fun releaseBackOverSourceIsNeverACrossMove() {
        // The observer feeds the up position before the library ends the drag: the last
        // sample over the SOURCE pane clears the armed target, so the release falls
        // through to the ordinary intra-list reorder path.
        val c = SplitDragCoordinator()
        val dropped = Recorder()
        c.updatePane(0, pane(inLeft))
        c.updatePane(1, pane(inRight, recorder = dropped))
        c.beginDrag(0, 42L)
        c.updateDrag(Offset(150f, 50f)) // crossed into the target: armed
        assertNotNull(c.dropTarget)
        c.updateDrag(Offset(50f, 50f)) // lifted again over the source pane
        assertNull(c.dropTarget)
        assertFalse(c.endDrag())
        assertEquals(0, dropped.calls)
    }

    @Test
    fun endDragRevalidatesTheTargetAtTheLastPointer() {
        // Second line of defense: even with a target still armed, endDrag re-hit-tests
        // the last known pointer; a target that no longer contains it (the pane gave a
        // different answer since the last sample) does not receive the drop.
        val c = SplitDragCoordinator()
        val dropped = Recorder()
        var targetAnswers = true
        c.updatePane(0, pane(inLeft))
        c.updatePane(
            1,
            SplitDragCoordinator.PaneHandle(
                acceptsDrops = { true },
                onDropHere = { id, parent ->
                    dropped.calls++
                    dropped.taskId = id
                    dropped.parentTaskId = parent
                },
                hitTest = {
                    if (targetAnswers && inRight.contains(it)) {
                        SplitDragCoordinator.PaneDropHit(0L, insertIndex = 1, ghostIndent = 1)
                    } else {
                        null
                    }
                },
            ),
        )
        c.beginDrag(0, 42L)
        c.updateDrag(Offset(150f, 50f))
        assertNotNull(c.dropTarget)
        targetAnswers = false // the pane stopped accepting this position before release
        assertFalse(c.endDrag())
        assertEquals(0, dropped.calls)
        assertFalse(c.dragging)
    }
}
