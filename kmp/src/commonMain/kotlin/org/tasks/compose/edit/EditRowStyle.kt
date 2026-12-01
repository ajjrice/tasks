package org.tasks.compose.edit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
}

val DEFAULT_EDIT_ROW_STYLE = EditRowStyle()

/** Edit-row appearance; defaults until TaskEditScreen provides the stored one. */
val LocalEditRowStyle = compositionLocalOf { DEFAULT_EDIT_ROW_STYLE }
