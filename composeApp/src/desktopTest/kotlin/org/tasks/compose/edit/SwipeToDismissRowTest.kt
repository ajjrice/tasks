package org.tasks.compose.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The stock-M3 swipe-to-dismiss subtask row: a completed left-swipe deletes,
 * a short drag springs back without firing, and taps on the row stay
 * independent of the gesture.
 */
@OptIn(ExperimentalTestApi::class)
class SwipeToDismissRowTest {
    private fun ui(deleted: () -> Int, clicks: () -> Int, block: RowFixture.() -> Unit) {
        var deletes = 0
        var rowClicks = 0
        runComposeUiTest {
            setContent {
                MaterialTheme {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    ) {
                        LazyColumn(modifier = Modifier.width(240.dp)) {
                            item {
                                SwipeToDismissRow(
                                    enabled = true,
                                    rowBackground = Color(0xFF0000FF),
                                    onDelete = { deletes++ },
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("probe-row")
                                            .clickable { rowClicks++ },
                                    ) { Text("row") }
                                }
                            }
                        }
                    }
                }
            }
            waitForIdle()
            block(
                RowFixture(
                    drag = { dx ->
                        val row = onNodeWithTag("probe-row", useUnmergedTree = true)
                        val c = row.fetchSemanticsNode().boundsInRoot.center
                        row.performTouchInput {
                            down(c)
                            moveTo(c + androidx.compose.ui.geometry.Offset(dx, 0f))
                            up()
                        }
                        waitForIdle()
                    },
                    tap = {
                        onNodeWithTag("probe-row", useUnmergedTree = true).performTouchInput {
                            down(center)
                            up()
                        }
                        waitForIdle()
                    },
                ),
            )
            assertEquals("deletes", deleted(), deletes)
            assertEquals("rowClicks", clicks(), rowClicks)
        }
    }

    private class RowFixture(val drag: (Float) -> Unit, val tap: () -> Unit)

    @Test
    fun fullSwipeDeletes() = ui({ 1 }, { 0 }) {
        drag(-200f)
    }

    @Test
    fun shortDragSpringsBackWithoutDeleting() = ui({ 0 }, { 0 }) {
        drag(-30f)
    }

    @Test
    fun tapOpensRowWithoutDeleting() = ui({ 0 }, { 1 }) {
        tap()
    }
}
