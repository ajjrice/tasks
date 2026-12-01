package org.tasks.compose.edit

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The edit pane's defer row offers one-tap durations that hide the task until
 * now + duration (start date), without a due date or clock-time entry.
 */
@OptIn(ExperimentalTestApi::class)
class DeferRowTest {

    @Test
    fun allSixDurationsAreDisplayed() {
        runComposeUiTest {
            setContent {
                MaterialTheme {
                    DeferRow(onSelect = {})
                }
            }
            listOf("15m", "30m", "1h", "2h", "4h", "8h").forEach {
                onNodeWithText(it).assertIsDisplayed()
            }
        }
    }

    @Test
    fun tappingADurationReportsItsMinutes() {
        var selected: Int? = null
        runComposeUiTest {
            setContent {
                MaterialTheme {
                    DeferRow(onSelect = { minutes -> selected = minutes })
                }
            }
            onNodeWithText("2h").performClick()
            assertEquals(120, selected)
            onNodeWithText("15m").performClick()
            assertEquals(15, selected)
        }
    }
}
