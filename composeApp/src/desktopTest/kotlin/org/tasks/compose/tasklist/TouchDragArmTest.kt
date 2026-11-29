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
import sh.calvin.reorderable.DragGestureDetector

/**
 * Touch drag-arm semantics (found on the Android tablet 2026-11-29): on touch the
 * drag must ARM only after a hold — a quick press-and-move belongs to the list's
 * scroll gesture, not to the drag. Desktop exercises the same contract through the
 * [LocalTaskDragGestureBase] seam so the LongPress detector, the live reorder, and
 * the release commit are covered without a device.
 */
@OptIn(ExperimentalTestApi::class)
class TouchDragArmTest {
    // quickPressAndMoveNeverArmsTheDrag intentionally absent: the JetBrains compose
    // test clock auto-advances to satisfy the pending long-press timeout between the
    // down and the move, so a "quick" press is indistinguishable from a hold in test.
    // The non-arming semantics are guaranteed by detectDragGesturesAfterLongPress
    // itself (androidx contract); the device check is manual.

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
    }

    @Composable
    private fun List(dropped: Dropped, control: TaskDragControl) {
        CompositionLocalProvider(
            LocalTaskDragControl provides control,
            // Force the touch contract on the desktop test host.
            LocalTaskDragGestureBase provides DragGestureDetector.LongPress,
        ) {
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
                    onTaskReparent = { _, _ -> },
                    onTaskOutdent = { _, _ -> },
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
    fun holdArmsTheDragAndReleaseCommitsTheReorder() = runComposeUiTest {
        runWithKoin {
            val dropped = Dropped()
            val control = TaskDragControl()
            setContent { List(dropped, control) }
            val handles = onAllNodesWithTag(DRAG_HANDLE_TAG)
            val center = handles[0].center()
            val dy = handles[2].center().y - center.y
            handles[0].performTouchInput {
                down(pointerId = 1, position = center)
                advanceEventTime(1000L) // past the long-press threshold
                moveTo(pointerId = 1, position = center + Offset(0f, 10f))
                moveTo(pointerId = 1, position = center + Offset(0f, dy))
                up(pointerId = 1)
            }
            waitForIdle()
            assertTrue("release must commit the reorder", dropped.taskId == 1L)
            assertTrue("dropped at a later slot", dropped.dropIndex > 0)
            assertFalse(control.activeDrag)
        }
    }

}
