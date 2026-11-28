package org.tasks.compose.tasklist

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import sh.calvin.reorderable.DragGestureDetector

/**
 * Detects the same press-and-drag as [DragGestureDetector.Press], but abortable
 * mid-drag. Compose pointer gestures have no key binding; Escape arrives through
 * [TaskDragControl] and bumps [cancelRequests]. The watcher then calls the
 * detector's `onDragCancel` and tears the underlying gesture loop down, so the
 * library's draggable modifier ends the drag exactly as it does for a pointer-up
 * release - it routes both end and cancel through its `onDragStopped` - and the
 * app side distinguishes the two with its own cancel flag, restoring the pre-drag
 * order instead of committing the drop.
 *
 * [cancelRequests] is a monotonically-bumped token rather than a boolean so a
 * cancel that lands between two drags can never pre-arm the next one: the watcher
 * only observes changes DURING its own gesture (the detector is only running
 * while a gesture is in flight).
 */
internal class CancellableDragGestureDetector(
    private val cancelRequests: StateFlow<Long>,
) : DragGestureDetector {
    override suspend fun PointerInputScope.detect(
        onDragStart: (Offset) -> Unit,
        onDragEnd: () -> Unit,
        onDragCancel: () -> Unit,
        onDrag: (change: PointerInputChange, dragAmount: Offset) -> Unit,
    ): Unit {
        coroutineScope {
            var settled = false
            val gesture = launch(start = CoroutineStart.UNDISPATCHED) {
                with(DragGestureDetector.Press) {
                    detect(
                        onDragStart = onDragStart,
                        onDragEnd = {
                            if (!settled) {
                                settled = true
                                onDragEnd()
                            }
                        },
                        onDragCancel = {
                            if (!settled) {
                                settled = true
                                onDragCancel()
                            }
                        },
                        onDrag = onDrag,
                    )
                }
            }
            val watcher = launch {
                val observed = cancelRequests.value
                cancelRequests.first { it != observed }
                if (!settled) {
                    settled = true
                    onDragCancel()
                }
                gesture.cancel()
            }
            gesture.join()
            watcher.cancel()
        }
    }
}
