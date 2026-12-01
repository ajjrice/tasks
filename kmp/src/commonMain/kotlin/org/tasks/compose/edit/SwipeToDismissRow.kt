package org.tasks.compose.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.tasks.compose.components.SymbolIcon
import org.tasks.themes.TasksIcons
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.delete

/**
 * A list row that deletes itself on a completed left-swipe, built on the stock
 * Material 3 [SwipeToDismissBox] (Alex, 2026-12-01: prefer stock M3 components).
 *
 * Binary UX by design: swiping past the M3 positional threshold (56dp) settles
 * the box EndToStart and `onDismiss` fires [onDelete]; a shorter swipe springs
 * the row back and nothing happens. The caller's delete removes the row from
 * the list, so the box never needs to re-settle.
 *
 * The dismiss tile is revealed behind the row while dragging. [rowBackground]
 * must be opaque: the dismissing row slides over the tile.
 *
 * Verified against the bundled material3 1.12.0-alpha03 sources: onDismiss is
 * invoked from a LaunchedEffect keyed on state.settledValue, only when settled
 * in a dismiss direction — mid-drag anchor crossings never fire it.
 */
@Composable
fun SwipeToDismissRow(
    enabled: Boolean,
    rowBackground: Color,
    onDelete: () -> Unit,
    content: @Composable () -> Unit,
) {
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = enabled,
        gesturesEnabled = enabled,
        onDismiss = { onDelete() },
        backgroundContent = {
            Row(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .clipToBounds()
                        .background(MaterialTheme.colorScheme.errorContainer),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.width(88.dp).testTag(SWIPE_DELETE_TAG),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    SymbolIcon(
                        name = TasksIcons.DELETE,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        text = stringResource(Res.string.delete),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        },
        content = {
            Box(modifier = Modifier.fillMaxWidth().background(rowBackground)) {
                content()
            }
        },
    )
}

/** Test tag for the swipe-to-dismiss delete tile of a compact subtask row. */
const val SWIPE_DELETE_TAG = "subtask-swipe-delete"
