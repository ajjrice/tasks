package org.tasks.compose.edit

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import kotlinx.coroutines.launch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.tasks.compose.components.SymbolIcon

private val SwipeActionWidth = 112.dp

const val SWIPE_DELETE_TAG = "subtask-swipe-delete"

/** One trailing action tile revealed by swiping a [SwipeToRevealRow]. */
class SwipeRevealAction(
    val icon: String,
    val label: String,
    val containerColor: Color,
    val contentColor: Color,
    val testTag: String,
    val onClick: () -> Unit,
)

/**
 * Swipe-to-reveal-actions row, Thunderbird-style: the row keeps its own opaque
 * [rowBackground] and slides left over trailing action tiles that stay put
 * behind it — the row itself is never tinted. Dragging reveals one tile per
 * [SwipeActionWidth] of travel and snaps to the nearest whole tile count; a
 * revealed tile fires its action on tap, and dragging right (or tapping the
 * row) retracts the panel. The horizontal draggable only claims gestures the
 * row's children (title field, buttons) don't consume first, so text editing
 * and the drag handle are unaffected.
 *
 * The panel is a `matchParentSize` Box with the tiles centred into its trailing
 * edge: the pre-existing (and on-device-verified) swipe-to-delete took exactly
 * that shape, while an aligned sibling `Row` painted nothing behind the sliding
 * row on Android (2026-12-01). Keep the panel in that shell.
 */
@Composable
fun SwipeToRevealRow(
    actions: List<SwipeRevealAction>,
    rowBackground: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val actionWidthPx = with(density) { SwipeActionWidth.toPx() }
    val maxOffsetPx = actionWidthPx * actions.size
    val offsetX = remember { Animatable(0f) }
    var revealed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(enabled) {
        if (!enabled) {
            offsetX.snapTo(0f)
            revealed = false
        }
    }
    Box(modifier = modifier.clipToBounds()) {
        // Trailing tiles, drawn behind the row inside a full-size panel. Each
        // tile is its own button so partial reveals expose whole actions only
        // (Gmail-style snapping); the panel itself is transparent.
        Box(
            modifier = Modifier
                .matchParentSize(),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Row(
                modifier = Modifier.fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                actions.forEachIndexed { index, action ->
                    // Tile i is fully visible once the row has moved
                    // (actions.size - i) * actionWidth pixels left.
                    val visible = -offsetX.value >= (actions.size - index) * actionWidthPx - 0.5f
                    Box(
                        modifier = Modifier
                            .width(SwipeActionWidth)
                            .fillMaxHeight()
                            .background(action.containerColor)
                            .clickable(enabled = visible && revealed, onClick = action.onClick)
                            .testTag(action.testTag),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SymbolIcon(
                                name = action.icon,
                                contentDescription = null,
                                tint = action.contentColor,
                            )
                            Text(
                                text = action.label,
                                color = action.contentColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 8.dp),
                            )
                        }
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(rowBackground)
                .graphicsLayer { translationX = offsetX.value }
                .draggable(
                    state = rememberDraggableState { delta ->
                        scope.launch {
                            offsetX.snapTo((offsetX.value + delta).coerceIn(-maxOffsetPx, 0f))
                        }
                    },
                    orientation = Orientation.Horizontal,
                    enabled = enabled && actions.isNotEmpty(),
                    onDragStopped = {
                        // Snap to the nearest whole tile count, at least one
                        // tile open if the drag moved meaningfully.
                        val tiles = (-offsetX.value / actionWidthPx)
                        val target = if (tiles >= 0.5f) {
                            kotlin.math.ceil(tiles).toInt().coerceAtMost(actions.size)
                        } else {
                            0
                        }
                        revealed = target > 0
                        offsetX.animateTo(-target * actionWidthPx, tween(150))
                    },
                )
                .clickable(enabled = revealed) {
                    revealed = false
                    scope.launch { offsetX.animateTo(0f, tween(150)) }
                },
        ) {
            content()
        }
    }
}
