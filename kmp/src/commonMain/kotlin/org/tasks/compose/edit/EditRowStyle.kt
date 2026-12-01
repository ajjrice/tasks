package org.tasks.compose.edit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import org.tasks.viewmodel.TaskEditPreferencesViewModel

/**
 * Row-level styling derived from the desktop "Edit screen options" pane, the
 * edit-screen twin of the task list's TaskRowStyle: the configured font size
 * (default 16) for the row value text and the configured row spacing (default
 * 16) as the vertical padding of each edit row.
 *
 * TaskEditScreen reads the two TasksPreferences keys and provides the derived
 * style through [LocalEditRowStyle]; the row composables (TaskEditCardRow /
 * TaskEditCardRowContent) consume it. Like the task list sliders this is an
 * occasionally-altered setting, not a hot path: a plain compositionLocalOf is
 * enough (no performance-tuned static provider needed).
 */
@Immutable
data class EditRowStyle(
    val fontSizeSp: Int = TaskEditPreferencesViewModel.DEFAULT_EDIT_FONT_SIZE,
    val rowSpacingDp: Int = TaskEditPreferencesViewModel.DEFAULT_EDIT_ROW_SPACING,
) {
    val fontSize: TextUnit = fontSizeSp.sp
    val rowSpacing = rowSpacingDp.dp

    /** Secondary/summary text: the value font shrunk by 2sp (floor 10). */
    val summaryFontSize: TextUnit = max(10, fontSizeSp - 2).sp

    /**
     * Title line box used to centre row icons on the first text line: the
     * scaled line height (bodyLarge's 1.5 ratio) between two row paddings.
     */
    val titleLineHeightSp: Float = fontSizeSp * 1.5f

    /**
     * Padding inside list cards around stacked rows (the subtask list). Half
     * the row spacing keeps the historic 8dp at the default 16, and collapses
     * to nothing at 0 so dense settings really are dense.
     */
    val innerCardSpacing = (rowSpacingDp / 2).dp
}

val DEFAULT_EDIT_ROW_STYLE = EditRowStyle()

/** Edit-row appearance; defaults until TaskEditScreen provides the stored one. */
val LocalEditRowStyle = compositionLocalOf { DEFAULT_EDIT_ROW_STYLE }
