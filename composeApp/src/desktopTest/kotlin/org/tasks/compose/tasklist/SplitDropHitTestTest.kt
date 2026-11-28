package org.tasks.compose.tasklist

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
 * The target-side hit test (row bounds, list-root insertion, outside-the-viewport nulls)
 * exercised against a REAL laid-out lazy list: row positions come from the semantics
 * tree of the same tree the list renders, so the layoutInfo coordinate contract
 * (item keys, offsets, viewport) is what actually runs.
 */
@OptIn(ExperimentalTestApi::class)
class SplitDropHitTestTest {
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

    private class Holder {
        lateinit var state: LazyListState
    }

    @Composable
    private fun ListWithState(holder: Holder, tasks: List<TaskContainer> = listOf(task(5, "One", 1), task(6, "Two", 2))) {
        MaterialTheme {
            Box(modifier = Modifier.fillMaxSize().testTag("list")) {
                val state = rememberLazyListState()
                holder.state = state
                TaskList(
                    tasks = SectionedDataSource(
                        tasks = tasks,
                        disableHeaders = true,
                    ),
                    filter = EmptyFilter(),
                    chipDataProvider = chips,
                    listState = state,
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

    @Test
    fun rowCenterHitsTheRowTaskAsParent() = runComposeUiTest {
        runWithKoin {
            val holder = Holder()
            setContent { ListWithState(holder) }
            // The laid-out row's centre, expressed in the list node's own space —
            // exactly what the coordinator hands the pane's hit test after
            // windowToLocal. Both come from the same root, so root bounds subtract.
            val row = onNodeWithText("Two").fetchSemanticsNode().boundsInRoot
            val local = Offset(row.center.x, row.center.y)
            val hit = hitTestSplitDrop(
                holder.state,
                local,
                displayKeys = listOf(5L, 6L),
                indentOf = { 0 },
            )
            assertNotNull(hit)
            assertEquals(6L, hit?.parentTaskId)
            // "Two" is the last display row: the ghost joins after it, indented one step.
            assertEquals(2, hit?.insertIndex)
            assertEquals(1, hit?.ghostIndent)
        }
    }

    @Test
    fun rowHitInsertsAfterTheWholeSubtree() = runComposeUiTest {
        runWithKoin {
            val holder = Holder()
            setContent {
                ListWithState(
                    holder,
                    listOf(task(5, "One", 1), task(6, "Kid", 2, indent = 1), task(7, "Three", 3)),
                )
            }
            val row = onNodeWithText("One").fetchSemanticsNode().boundsInRoot
            val local = Offset(row.center.x, row.center.y)
            val hit = hitTestSplitDrop(
                holder.state,
                local,
                displayKeys = listOf(5L, 6L, 7L),
                indentOf = { id -> if (id == 6L) 1 else 0 },
            )
            // Drop "into One" lands AFTER its child (append as last child): index 2,
            // before "Three", at one deeper indent.
            assertEquals(5L, hit?.parentTaskId)
            assertEquals(2, hit?.insertIndex)
            assertEquals(1, hit?.ghostIndent)
        }
    }

    @Test
    fun outsideTheViewportNeverHits() = runComposeUiTest {
        runWithKoin {
            val holder = Holder()
            setContent { ListWithState(holder) }
            val info = holder.state.layoutInfo
            assertNull(hitTestSplitDrop(holder.state, Offset(-1f, 5f)))
            assertNull(hitTestSplitDrop(holder.state, Offset(info.viewportSize.width + 1f, 5f)))
            assertNull(hitTestSplitDrop(holder.state, Offset(5f, info.viewportSize.height + 1f)))
        }
    }

    @Test
    fun emptySpaceBelowRowsHitsTheListRootAtListEnd() = runComposeUiTest {
        runWithKoin {
            val holder = Holder()
            setContent { ListWithState(holder) }
            val info = holder.state.layoutInfo
            val hit = hitTestSplitDrop(
                holder.state,
                Offset(info.viewportSize.width / 2f, info.viewportSize.height - 60f),
                displayKeys = listOf(5L, 6L),
                indentOf = { 0 },
            )
            assertNotNull(hit)
            assertEquals(0L, hit?.parentTaskId)
            // Root drops append at the very end of the list, unindented.
            assertEquals(2, hit?.insertIndex)
            assertEquals(0, hit?.ghostIndent)
        }
    }
}
