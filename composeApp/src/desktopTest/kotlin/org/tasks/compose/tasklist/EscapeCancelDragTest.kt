package org.tasks.compose.tasklist

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.tasks.InMemoryDataStore
import org.tasks.compose.chips.ChipDataProvider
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
 * Escape-cancel of a manual-sort drag (requested 2026-11-28): pressing Escape while
 * a drag is in flight must abort it and return the task to its original position -
 * no drop, no reparent, no cross-pane move.
 *
 * The chrome's Escape key handling ([org.tasks.compose.PlatformBackHandler] on the
 * AWT layer) cannot fire inside a Compose UI test, so the test drives the seam the
 * chrome uses: the [TaskDragControl] channel the dragging TaskList claims mid-gesture.
 * Invoking control.cancelDrag() is exactly what the chrome's back handler does.
 */
@OptIn(ExperimentalTestApi::class)
class EscapeCancelDragTest {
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

    private fun task(id: Long, title: String, order: Long, indent: Int = 0) = TaskContainer(
        task = Task(id = id, title = title, remoteId = "uuid-$id", parent = 0),
        primarySort = order,
        indent = indent,
    )

    private fun list() = SectionedDataSource(
        tasks = listOf(
            task(1, "A", 1),
            task(2, "B", 2),
            task(3, "C", 3),
        ),
        disableHeaders = true,
    )

    private class Dropped {
        var taskId: Long? = null
        var dropIndex: Int = -1
        var reparentTaskId: Long? = null
        var outdentTaskId: Long? = null
    }

    @Composable
    private fun List(dropped: Dropped, control: TaskDragControl) {
        CompositionLocalProvider(LocalTaskDragControl provides control) {
            MaterialTheme {
                TaskList(
                    tasks = list(),
                    filter = EmptyFilter(),
                    chipDataProvider = chips,
                    dragEnabled = true,
                    onTaskDrop = { taskId, dropIndex ->
                        dropped.taskId = taskId
                        dropped.dropIndex = dropIndex
                    },
                    onTaskReparent = { taskId, _ -> dropped.reparentTaskId = taskId },
                    onTaskOutdent = { taskId, _ -> dropped.outdentTaskId = taskId },
                    onTaskClick = {},
                    onCompleteTask = { _, _ -> },
                )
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

    private fun SemanticsNodeInteraction.center(): Offset = fetchSemanticsNode().boundsInRoot.center

    @Test
    fun draggingRowRegistersTheCancelChannelAndReleaseClearsIt() = runComposeUiTest {
        runWithKoin {
            val control = TaskDragControl()
            setContent { List(Dropped(), control) }
            assertFalse(control.activeDrag)
            val handles = onAllNodesWithTag(DRAG_HANDLE_TAG)
            val dy = handles[2].center().y - handles[0].center().y
            handles[0].performTouchInput {
                down(center)
                moveTo(center + Offset(0f, dy))
            }
            assertTrue(control.activeDrag)
            handles[0].performTouchInput { up() }
            waitForIdle()
            assertFalse(control.activeDrag)
        }
    }

    @Test
    fun cancelMidDragRestoresOrderAndCommitsNothing() = runComposeUiTest {
        runWithKoin {
            val dropped = Dropped()
            val control = TaskDragControl()
            setContent { List(dropped, control) }
            val aTop = onNodeWithText("A").center().y
            val handles = onAllNodesWithTag(DRAG_HANDLE_TAG)
            val dy = handles[2].center().y - handles[0].center().y

            // Press and drag row A onto row C's slot, WITHOUT releasing: the live
            // reorder moves A's display slot to the end, so B rises to A's old spot.
            handles[0].performTouchInput {
                down(center)
                moveTo(center + Offset(0f, dy))
            }
            waitForIdle()
            assertTrue("drag must have reordered live", onNodeWithText("B").center().y <= aTop + 1f)
            assertTrue(control.activeDrag)

            // What the chrome's Escape handler does mid-drag:
            control.cancelDrag()
            waitForIdle()

            // Release after the cancel: nothing is committed...
            handles[0].performTouchInput { up() }
            waitForIdle()
            assertNull(dropped.taskId)
            assertNull(dropped.reparentTaskId)
            assertNull(dropped.outdentTaskId)

            // ...and the rows are back in their original order (A above B above C).
            val a = onNodeWithText("A").center().y
            val b = onNodeWithText("B").center().y
            val c = onNodeWithText("C").center().y
            assertTrue("A must return above B (a=$a b=$b)", a < b)
            assertTrue("B must sit above C (b=$b c=$c)", b < c)

            // The channel is released again, so the next Escape goes to the chrome.
            assertFalse(control.activeDrag)
        }
    }

    @Test
    fun cancelWithoutADragIsANoOp() {
        val control = TaskDragControl()
        control.cancelDrag()
        assertFalse(control.activeDrag)
    }

    @Test
    fun endByNonOwnerDoesNotClearTheChannel() {
        val control = TaskDragControl()
        val owner = { }
        val stranger = { }
        control.begin(owner)
        control.end(stranger)
        assertTrue(control.activeDrag)
        control.end(owner)
        assertFalse(control.activeDrag)
    }
}
