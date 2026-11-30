package org.tasks.compose.sort

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnySibling
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.todoroo.astrid.core.SortHelper
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The shared sort & grouping sheet carries a "Show blocked" switch (default on):
 * switching it off hides blocked tasks from the list.
 */
@OptIn(ExperimentalTestApi::class)
class SortSheetShowBlockedTest {

    @Test
    fun showBlockedSwitchIsDisplayedAndToggles() {
        val toggled = mutableListOf<Boolean>()
        runComposeUiTest {
            setContent {
                MaterialTheme {
                    // Same wrapper the sort sheet uses in the app (App.kt)
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .fillMaxWidth(),
                    ) {
                        BottomSheetContent(
                            groupMode = SortHelper.GROUP_NONE,
                            sortMode = SortHelper.SORT_DUE,
                            completedMode = SortHelper.SORT_COMPLETED,
                            subtaskMode = SortHelper.SORT_MANUAL,
                            sortAscending = true,
                            groupAscending = true,
                            completedAscending = true,
                            subtaskAscending = true,
                            manualSort = false,
                            astridSort = false,
                            completedAtBottom = false,
                            showCompleted = true,
                            showCompletedSubtasks = true,
                            showHidden = true,
                            showBlocked = true,
                            showCompletedAndHiddenOptions = true,
                            completedAndHiddenEnabled = true,
                            setSortAscending = {},
                            setGroupAscending = {},
                            setCompletedAscending = {},
                            setSubtaskAscending = {},
                            setCompletedAtBottom = {},
                            setShowCompleted = {},
                            setShowCompletedSubtasks = {},
                            setShowHidden = {},
                            setShowBlocked = { toggled.add(it) },
                            clickGroupMode = {},
                            clickSortMode = {},
                            clickCompletedMode = {},
                            clickSubtaskMode = {},
                        )
                    }
                }
            }
            waitForIdle()
            onNodeWithText("Show blocked").assertIsDisplayed()
            onNodeWithText("Show blocked").performClick()
            waitForIdle()
        }
        assertEquals(listOf(false), toggled)
    }
}