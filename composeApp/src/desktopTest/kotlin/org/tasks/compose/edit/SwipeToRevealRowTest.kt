package org.tasks.compose.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The Thunderbird-style reveal row: swiping a subtask row left reveals the
 * trailing action tile, and tapping the revealed tile fires its action; the
 * row content itself stays interactive and untinted.
 */
@OptIn(ExperimentalTestApi::class)
class SwipeToRevealRowTest {
    @Test
    fun swipeRevealsTileAndTapFiresAction() {
        var deleted = 0
        var rowClicks = 0
        runComposeUiTest {
            setContent {
                MaterialTheme {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                    ) {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            item {
                                SwipeToRevealRow(
                                    actions = listOf(
                                        SwipeRevealAction(
                                            icon = "delete",
                                            label = "DELETE",
                                            containerColor = Color(0xFFFF0000),
                                            contentColor = Color.White,
                                            testTag = "probe-tile",
                                            onClick = { deleted++ },
                                        ),
                                    ),
                                    rowBackground = Color(0xFF0000FF),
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
            val row = onNodeWithTag("probe-row", useUnmergedTree = true)
            val c = row.fetchSemanticsNode().boundsInRoot.center
            row.performTouchInput {
                down(Offset(c.x - 20f, c.y))
                moveTo(Offset(c.x - 200f, c.y))
                up()
            }
            waitForIdle()
            val tile = onNodeWithTag("probe-tile", useUnmergedTree = true)
            tile.assertIsDisplayed()
            // Tap the tile centre directly; the row must not swallow it.
            tile.performTouchInput { click(center) }
            waitForIdle()
            assertEquals(1, deleted)
            assertEquals(0, rowClicks)
        }
    }
}
