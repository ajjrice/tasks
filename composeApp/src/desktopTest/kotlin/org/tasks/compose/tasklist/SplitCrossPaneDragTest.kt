package org.tasks.compose.tasklist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.tasks.InMemoryDataStore
import org.tasks.compose.chips.ChipDataProvider
import org.tasks.compose.split.SplitDragCoordinator
import org.tasks.data.SubtaskTreeRegistry
import org.tasks.data.TaskContainer
import org.tasks.data.entity.Task
import org.tasks.filters.CaldavListCache
import org.tasks.filters.EmptyFilter
import org.tasks.preferences.TasksPreferences
import org.tasks.tasklist.SectionedDataSource
import kotlinx.coroutines.flow.emptyFlow
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

/**
 * Cross-pane drag end-to-end (SPEC-split-screen-lists.md P2): two real TaskLists under
 * one split coordinator, real pointer gestures crossing the pane boundary. Verifies the
 * routing contract — a release over the neighbouring pane's ROW drops under that row,
 * over empty space drops at the list root, and a release back over the source pane
 * keeps today's intra-list semantics untouched.
 */
@OptIn(ExperimentalTestApi::class)
class SplitCrossPaneDragTest {
    private val chips = ChipDataProvider(
        caldavLists = CaldavListCache(
            mock {
                on { watchAccounts() } doReturn emptyFlow()
                on { subscribeToCalendars() } doReturn emptyFlow()
            }
        ),
        tagDataDao = mock { on { subscribeToTags() } doReturn emptyFlow() },
        refreshBroadcaster = mock(),
    )

    private fun task(id: Long, title: String, order: Long) = TaskContainer(
        task = Task(id = id, title = title, remoteId = "uuid-$id", parent = 0),
        primarySort = order,
        indent = 0,
    )

    private fun list(vararg tasks: TaskContainer) = SectionedDataSource(
        tasks = tasks.toList(),
        disableHeaders = true,
    )

    private class Captured {
        var crossCalls = 0
        var crossTaskId: Long? = null
        var crossParentId: Long? = null
        var intraDropTaskId: Long? = null
        var intraDropIndex = -1
        var reparentTaskId: Long? = null
        var outdentTaskId: Long? = null
    }

    @Composable
    private fun TwoPanes(captured: Captured, coordinator: SplitDragCoordinator) {
        MaterialTheme {
            Row {
                Box(Modifier.weight(1f).testTag("pane-a")) {
                    TaskList(
                        tasks = list(task(1, "A", 1), task(2, "B", 2)),
                        filter = EmptyFilter(),
                        chipDataProvider = chips,
                        dragEnabled = true,
                        onTaskDrop = { taskId, index ->
                            captured.intraDropTaskId = taskId
                            captured.intraDropIndex = index
                        },
                        onTaskReparent = { taskId, _ -> captured.reparentTaskId = taskId },
                        onTaskOutdent = { taskId, _ -> captured.outdentTaskId = taskId },
                        onTaskClick = {},
                        onCompleteTask = { _, _ -> },
                        splitDragCoordinator = coordinator,
                        splitPaneIndex = 0,
                        splitAcceptsDrops = true,
                        onSplitDropHere = { taskId, parent ->
                            captured.crossCalls++
                            captured.crossTaskId = taskId
                            captured.crossParentId = parent
                        },
                    )
                }
                Box(Modifier.weight(1f).testTag("pane-b")) {
                    TaskList(
                        tasks = list(task(11, "X", 1), task(12, "Y", 2)),
                        filter = EmptyFilter(),
                        chipDataProvider = chips,
                        dragEnabled = true,
                        onTaskClick = {},
                        onCompleteTask = { _, _ -> },
                        splitDragCoordinator = coordinator,
                        splitPaneIndex = 1,
                        splitAcceptsDrops = true,
                        onSplitDropHere = { taskId, parent ->
                            captured.crossCalls++
                            captured.crossTaskId = taskId
                            captured.crossParentId = parent
                        },
                    )
                }
            }
        }
    }

    private fun runWithKoin(block: () -> Unit) {
        startKoin {
            modules(
                module {
                    single { SubtaskTreeRegistry() }
                    single { TasksPreferences(InMemoryDataStore()) }
                }
            )
        }
        try {
            block()
        } finally {
            stopKoin()
        }
    }

    @Test
    fun dropOnOtherPanesRowDropsUnderThatRow() = runComposeUiTest {
        runWithKoin {
            val captured = Captured()
            setContent { TwoPanes(captured, SplitDragCoordinator()) }
            val handles = onAllNodesWithTag(DRAG_HANDLE_TAG)
            // Pane order is tree order: handles[0..1] belong to pane A.
            handles[0].dragTo(onNodeWithText("Y"))
            assertEquals(1, captured.crossCalls)
            assertEquals(1L, captured.crossTaskId)
            assertEquals(12L, captured.crossParentId)
            // The intra-list callbacks must NOT also fire for a cross-pane release.
            assertNull(captured.intraDropTaskId)
            assertNull(captured.reparentTaskId)
            assertNull(captured.outdentTaskId)
        }
    }

    @Test
    fun dropOnOtherPanesEmptySpaceDropsAtTheRoot() = runComposeUiTest {
        runWithKoin {
            val captured = Captured()
            setContent { TwoPanes(captured, SplitDragCoordinator()) }
            val handles = onAllNodesWithTag(DRAG_HANDLE_TAG)
            // The pane centre sits well below the two short rows: background hit.
            handles[0].dragTo(onNodeWithTag("pane-b"))
            assertEquals(1, captured.crossCalls)
            assertEquals(1L, captured.crossTaskId)
            assertEquals(0L, captured.crossParentId)
            assertNull(captured.intraDropTaskId)
        }
    }

    @Test
    fun releaseOverTheSourcePaneKeepsIntraListBehavior() = runComposeUiTest {
        runWithKoin {
            val captured = Captured()
            setContent { TwoPanes(captured, SplitDragCoordinator()) }
            val handles = onAllNodesWithTag(DRAG_HANDLE_TAG)
            handles[1].dragTo(handles[0])
            assertEquals(0, captured.crossCalls)
            assertEquals(2L, captured.intraDropTaskId)
            assertEquals(0, captured.intraDropIndex)
        }
    }

    @Test
    fun dragAcrossThenBackAndReleasedOverSourceSettlesHomeWithNoMove() = runComposeUiTest {
        runWithKoin {
            val captured = Captured()
            val coordinator = SplitDragCoordinator()
            setContent { TwoPanes(captured, coordinator) }
            val handles = onAllNodesWithTag(DRAG_HANDLE_TAG)
            val home = handles[0].center()
            val overY = onNodeWithText("Y").fetchSemanticsNode().boundsInRoot.center
            // The device-reported hang (2026-11-29): drag over the other pane, drift
            // BACK without releasing, release over the source. The task must settle
            // home: no cross-pane move, no intra-list drop (the source display froze
            // while away, so the release position IS the original position), and the
            // coordinator must not hold a live target afterwards.
            handles[0].performTouchInput {
                down(home)
                advanceEventTime(80)
                // Gradual crossing: the FIRST small moves may still reorder the source
                // (the library sees the move before the pane observer arms the freeze,
                // same as on device), but every move once the pointer is over the
                // other pane is frozen, and the trip back unfreezes into the original
                // order. Steps + dwells mirror real pointer travel.
                for (i in 1..6) {
                    moveTo(home + (overY - home) * (i / 6f))
                    advanceEventTime(16)
                }
                advanceEventTime(80)
                for (i in 1..6) {
                    moveTo(overY + (home - overY) * (i / 6f))
                    advanceEventTime(16)
                }
                advanceEventTime(80)
                up()
            }
            waitForIdle()
            assertEquals(0, captured.crossCalls)
            assertNull(captured.intraDropTaskId)
            assertNull(captured.reparentTaskId)
            assertNull(captured.outdentTaskId)
            assertNull(coordinator.dropTarget)
            assertEquals(false, coordinator.dragging)
            onNodeWithTag(SPLIT_GHOST_TAG).assertDoesNotExist()
            onAllNodesWithTag(SPLIT_ROW_AWAY_TAG).assertCountEquals(0)
        }
    }

    @Test
    fun draggingOverTheOtherPaneInsertsAGhostRowBeforeRelease() = runComposeUiTest {
        runWithKoin {
            val captured = Captured()
            val coordinator = SplitDragCoordinator()
            setContent { TwoPanes(captured, coordinator) }
            onNodeWithTag(SPLIT_GHOST_TAG).assertDoesNotExist()

            // Drive the coordinator exactly the way the source pane's pointer observer
            // does mid-drag (a gesture-scope cannot be observed mid-move in tests).
            val overY = onNodeWithText("Y").fetchSemanticsNode().boundsInRoot.center
            coordinator.beginDrag(0, 1L, "Carry me")
            coordinator.updateDrag(overY)
            waitForIdle()

            // The ghost occupies the target list, carrying the dragged task's title,
            // and the routed parent is the hovered row.
            onNodeWithTag(SPLIT_GHOST_TAG).assertExists()
            onNodeWithText("Carry me").assertExists()
            assertEquals(12L, coordinator.dropTarget?.parentTaskId)

            coordinator.endDrag()
            waitForIdle()
            assertEquals(1, captured.crossCalls)
            assertEquals(12L, captured.crossParentId)
            onNodeWithTag(SPLIT_GHOST_TAG).assertDoesNotExist()
        }
    }
}

// Same down → single big move → up choreography as DragReorderUiTest's private helper
// (file-private there; a cross-pane jump is exactly the same event sequence).
private fun SemanticsNodeInteraction.center(): Offset = fetchSemanticsNode().boundsInRoot.center

private fun SemanticsNodeInteraction.dragTo(other: SemanticsNodeInteraction) {
    val dy = other.center().y - center().y
    val dx = other.center().x - center().x
    performTouchInput {
        down(center)
        moveTo(center + Offset(dx, dy))
        up()
    }
}
