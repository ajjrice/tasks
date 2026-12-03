package org.tasks.compose.tasklist

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.tasks.compose.components.SymbolIcon
import org.tasks.themes.TasksIcons
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.collapse_all
import tasks.kmp.generated.resources.expand_all
import tasks.kmp.generated.resources.expand_to_level_1
import tasks.kmp.generated.resources.expand_to_level_2
import tasks.kmp.generated.resources.expand_to_level_3

/**
 * Subtask fold control for the task-list top bar.
 *
 * Default click = collapse all subtasks in the current list. Context-click (right-click on
 * desktop) or long-press (touch) opens a dropdown with the one-off expand actions: expand
 * all, or expand to depth 1/2/3 (rows at level N keep their children hidden).
 *
 * Deliberately not a toggle: lists already remember per-row expansion state, so the control
 * only ever applies a bulk one-off action.
 *
 * Visual: a flat top-bar glyph like [org.tasks.compose.settings.SettingsMenuButton] — no FAB
 * chrome; the icon carries the bar's content colour (Alex: top-bar tools should read as plain
 * glyphs on the bar background, matching the edit-pane controls).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SubtaskFoldMenuButton(
    modifier: Modifier = Modifier,
    onCollapseAll: () -> Unit = {},
    onExpandAll: () -> Unit = {},
    onExpandToLevel: (Int) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        // Flat clickable glyph. combinedClickable must be the sole gesture owner on this node:
        // layering it over a FAB/IconButton's own clickable cancels the long-press on touch
        // (Android ambiguous-gesture conflict — tap won, long-press silently did nothing).
        Box(
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .combinedClickable(
                    onClick = onCollapseAll,
                    onLongClick = { expanded = true },
                )
                .pointerInput(Unit) {
                    // Right-click opens the menu without firing the default action.
                    // detectTapGestures has no onSecondaryTap in compose-multiplatform
                    // 1.12.2 and PointerInputChange does not expose the button — read the
                    // raw event (skiko places carry PointerEvent.button; the touch actuals
                    // of isSecondaryButton report false, so this is inert on Android/iOS).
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
            SymbolIcon(
                TasksIcons.COLLAPSE_ALL,
                contentDescription = stringResource(Res.string.collapse_all),
                tint = LocalContentColor.current,
            )
        }
        FoldDropdown(
            expanded = expanded,
            onDismiss = { expanded = false },
            onCollapseAll = { expanded = false; onCollapseAll() },
            onExpandAll = { expanded = false; onExpandAll() },
            onExpandToLevel = { level -> expanded = false; onExpandToLevel(level) },
        )
    }
}

@Composable
private fun FoldDropdown(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onCollapseAll: () -> Unit,
    onExpandAll: () -> Unit,
    onExpandToLevel: (Int) -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
    ) {
        DropdownMenuItem(
            text = { Text(stringResource(Res.string.collapse_all)) },
            leadingIcon = { SymbolIcon(TasksIcons.COLLAPSE_ALL, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            onClick = onCollapseAll,
        )
        DropdownMenuItem(
            text = { Text(stringResource(Res.string.expand_all)) },
            leadingIcon = { SymbolIcon(TasksIcons.EXPAND_ALL, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
            onClick = onExpandAll,
        )
        val levelLabels: Map<Int, StringResource> = mapOf(
            1 to Res.string.expand_to_level_1,
            2 to Res.string.expand_to_level_2,
            3 to Res.string.expand_to_level_3,
        )
        levelLabels.forEach { (level, label) ->
            DropdownMenuItem(
                text = { Text(stringResource(label)) },
                leadingIcon = { SymbolIcon(TasksIcons.ACCOUNT_TREE, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                onClick = { onExpandToLevel(level) },
            )
        }
    }
}
