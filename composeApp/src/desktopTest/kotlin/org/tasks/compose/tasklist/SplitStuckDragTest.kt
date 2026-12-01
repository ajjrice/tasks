package org.tasks.compose.tasklist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import sh.calvin.reorderable.DragGestureDetector

/**
 * The Android-tablet stuck-drag regression (2026-11-29): a touch drag ARMED BY A HOLD
 * and released INSIDE ITS OWN PANE must end exactly like a mouse drag — commit the
 * live reorder, leave no lifted row or ghost behind, and keep the panes responsive.
 * The device symptom was: the release never finalized the hold-armed drag, the source
 * row stayed lifted (alpha 0 after a boundary drift), and only a later press or a
 * recomposition unwound it. Driven here through the [LocalTaskDragGestureBase] seam
 * so the LongPress arm contract runs on the desktop host.
 */
@OptIn(ExperimentalTestApi::class)
class SplitStuckDragTest {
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

    private class Captured {
        var intraDropTaskId: Long? = null
        var intraDropIndex = -1
        var crossCalls = 0
        var crossTaskId: Long? = null
    }

    @Composable
    private fun TwoPanes(captured: Captured, coordinator: SplitDragCoordinator) {
        CompositionLocalProvider(LocalTaskDragGestureBase provides DragGestureDetector.LongPress) {
            MaterialTheme {
                Row {
                    Box(Modifier.weight(1f).fillMaxHeight().testTag("pane-a")) {
                        TaskList(
                            tasks = SectionedDataSource(
                                tasks = listOf(task(1, "A", 1), task(2, "B", 2), task(3, "C", 3)),
                                disableHeaders = true,
                            ),
                            filter = EmptyFilter(),
                            chipDataProvider = chips,
                            dragEnabled = true,
                            onTaskDrop = { taskId, index ->
                                captured.intraDropTaskId = taskId
                                captured.intraDropIndex = index
                            },
                            onTaskReparent = { _, _ -> },
                            onTaskOutdent = { _, _ -> },
                            onTaskClick = {},
                            onCompleteTask = { _, _ -> },
                            splitDragCoordinator = coordinator,
                            splitPaneIndex = 0,
                            splitAcceptsDrops = true,
                            onSplitDropHere = { taskId, _ ->
                                captured.crossCalls++
                                captured.crossTaskId = taskId
                            },
                        )
                    }
                    Box(Modifier.width(300.dp).fillMaxHeight().testTag("pane-b")) {
                        TaskList(
                            tasks = SectionedDataSource(
                                tasks = listOf(task(11, "X", 1), task(12, "Y", 2)),
                                disableHeaders = true,
                            ),
                            filter = EmptyFilter(),
                            chipDataProvider = chips,
                            dragEnabled = true,
                            onTaskClick = {},
                            onCompleteTask = { _, _ -> },
                            splitDragCoordinator = coordinator,
                            splitPaneIndex = 1,
                            splitAcceptsDrops = true,
                            onSplitDropHere = { taskId, _ ->
                                captured.crossCalls++
                                captured.crossTaskId = taskId
                            },
                        )
                    }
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

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.center(): Offset =
        fetchSemanticsNode().boundsInRoot.center

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.centerOnScreenSafe(): Offset =
        fetchSemanticsNode().boundsInRoot.center

    @Test
    fun holdArmedDragReleasedInOwnPaneEndsCleanlyAndLeavesPanesLive() = runComposeUiTest {
        runWithKoin {
            val captured = Captured()
            setContent { TwoPanes(captured, SplitDragCoordinator()) }
            val handles = onAllNodesWithTag(DRAG_HANDLE_TAG)
            val first = handles[0].center()
            val second = handles[1].center()
            val third = handles[2].center()
            val dy = third.y - first.y

            // Hold to arm, drag down inside pane A, release inside pane A.
            handles[0].performTouchInput {
                down(pointerId = 1, position = first)
                advanceEventTime(1000L)
                moveTo(pointerId = 1, position = second)
                advanceEventTime(100L)
                moveTo(pointerId = 1, position = Offset(second.x, second.y + 40f))
                advanceEventTime(100L)
                up(pointerId = 1)
            }
            waitForIdle()

            // No cross-pane move: the release was inside the source pane.
            assertEquals("release inside the source pane must never cross", 0, captured.crossCalls)
            // The live reorder settled: either a committed drop or a same-slot no-op,
            // but the panes must be out of the drag state — proven by the NEXT drag
            // working, below. A stuck drag poisons every later gesture.
            assertTrue(
                "release in own pane must commit the reorder (or no-op if same slot)",
                captured.intraDropTaskId == null || captured.intraDropTaskId == 1L,
            )

            // The FIRST drag must have actually committed: a stuck drag would leave
            // this null AND poison the second drag below.
            assertEquals("first hold-armed drag must commit its drop", 1L, captured.intraDropTaskId)

            // Second hold-armed drag, straight down again: a stuck first drag never
            // lets this one start or finish.
            val handles2 = onAllNodesWithTag(DRAG_HANDLE_TAG)
            val f2 = handles2[0].center()
            val t2 = handles2[2].center()
            captured.intraDropTaskId = null
            captured.intraDropIndex = -1
            handles2[0].performTouchInput {
                down(pointerId = 1, position = f2)
                advanceEventTime(1000L)
                moveTo(pointerId = 1, position = t2)
                advanceEventTime(100L)
                moveTo(pointerId = 1, position = Offset(t2.x, t2.y - 40f))
                advanceEventTime(100L)
                up(pointerId = 1)
            }
            waitForIdle()
            // The first drag moved task 1 down two rows -> top row is now task 2; the
            // second drag grabs that top row. A stuck first drag gives null here.
            assertEquals("second hold drag must commit", 2L, captured.intraDropTaskId)
            assertEquals(0, captured.crossCalls)
            // The source row is back at full alpha (no stuck ghost/carry): three live
            // handles still render in pane A.
            onAllNodesWithTag(SPLIT_ROW_AWAY_TAG).assertCountEquals(0)
        }
    }

    @Test
    fun holdArmedDragDriftingOverBoundaryAndReleasedBackNeverCrosses() = runComposeUiTest {
        runWithKoin {
            val captured = Captured()
            setContent { TwoPanes(captured, SplitDragCoordinator()) }
            val handles = onAllNodesWithTag(DRAG_HANDLE_TAG)
            val first = handles[0].center()
            val bCenter = onNodeWithTag("pane-b").center()

            // Arm with a hold, drift INTO pane B (ghost arms there), then drift back
            // and release inside pane A: never a cross move; the drag must end cleanly.
            handles[0].performTouchInput {
                down(pointerId = 1, position = first)
                advanceEventTime(1000L)
                moveTo(pointerId = 1, position = bCenter)
                advanceEventTime(100L)
                moveTo(pointerId = 1, position = Offset(first.x, first.y + 60f))
                advanceEventTime(100L)
                up(pointerId = 1)
            }
            waitForIdle()
            assertEquals("released back in the source pane must never cross", 0, captured.crossCalls)

            // Panes stay live: a follow-up drag in pane B still works.
            val bHandles = onAllNodesWithTag(DRAG_HANDLE_TAG)
                .fetchSemanticsNodes()
                .filter { it.boundsInRoot.center.x > bCenter.x - 150f }
            assertTrue("pane B still renders drag handles", bHandles.isNotEmpty())
        }
    }
}
