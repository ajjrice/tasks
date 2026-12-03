package org.tasks.compose.tasklist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.tasks.compose.components.SymbolIcon
import org.tasks.service.UndoAction
import org.tasks.service.UndoStep
import org.tasks.service.UndoVerb
import org.tasks.themes.TasksIcons
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.redo
import tasks.kmp.generated.resources.undo
import tasks.kmp.generated.resources.undo_label_completed
import tasks.kmp.generated.resources.undo_label_deleted
import tasks.kmp.generated.resources.undo_label_restored
import tasks.kmp.generated.resources.undo_label_uncompleted

/**
 * Top-bar undo control.
 *
 * Click = undo the newest step. Long-press (or right-click) opens the history
 * menu: the most recent undoable steps, newest first; tapping an older entry
 * undoes back to it (newer steps go too — they can't be skipped, D2). The
 * bottom row is Redo, one step per tap (D3). Steps whose rows are gone
 * (purged trash, hard-deleted elsewhere) render greyed.
 *
 * Flat top-bar glyph matching the fold/sync tools: combinedClickable is the
 * sole gesture owner on its node (layering over a button's own clickable
 * silently kills long-press on touch).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun UndoMenuButton(
    modifier: Modifier = Modifier,
    steps: List<UndoStep> = emptyList(),
    canUndo: Boolean = false,
    canRedo: Boolean = false,
    onUndo: () -> Unit = {},
    onUndoThrough: (Long) -> Unit = {},
    onRedo: () -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .combinedClickable(
                    enabled = true,
                    onClick = { onUndo() },
                    onLongClick = { expanded = true },
                )
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            if (event.type == PointerEventType.Release &&
                                event.isSecondaryButton
                            ) {
                                expanded = true
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            // Empty history still leaves the button clickable (menu explains);
            // only the glyph dims, matching the disabled-content convention.
            SymbolIcon(
                TasksIcons.UNDO,
                contentDescription = stringResource(Res.string.undo),
                tint = LocalContentColor.current,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            steps.forEach { step ->
                DropdownMenuItem(
                    enabled = !step.invalid,
                    text = {
                        Text(
                            text = stringResource(verbLabel(step.verb), step.title) +
                                " · " + formatMenuTime(step.timestamp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    leadingIcon = {
                        SymbolIcon(
                            if (step.action is UndoAction.Restore) {
                                TasksIcons.RESTORE_FROM_TRASH
                            } else {
                                TasksIcons.UNDO
                            },
                            null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    onClick = {
                        expanded = false
                        onUndoThrough(step.id)
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                enabled = canRedo,
                text = { Text(stringResource(Res.string.redo)) },
                leadingIcon = {
                    SymbolIcon(TasksIcons.REDO, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                },
                onClick = {
                    expanded = false
                    onRedo()
                },
            )
        }
    }
}

private fun formatMenuTime(millis: Long): String {
    val local = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "%02d:%02d".format(local.hour, local.minute)
}

@Composable
private fun verbLabel(verb: UndoVerb): StringResource = when (verb) {
    UndoVerb.COMPLETED -> Res.string.undo_label_completed
    UndoVerb.UNCOMPLETED -> Res.string.undo_label_uncompleted
    UndoVerb.DELETED -> Res.string.undo_label_deleted
    UndoVerb.RESTORED -> Res.string.undo_label_restored
}
