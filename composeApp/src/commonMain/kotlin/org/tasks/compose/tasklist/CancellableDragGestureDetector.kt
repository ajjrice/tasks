package org.tasks.compose.tasklist

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import sh.calvin.reorderable.DragGestureDetector

/**
 * Test seam: forces the drag ARM semantics ([DragGestureDetector.Press] for
 * press-and-move, [DragGestureDetector.LongPress] for hold-then-drag) regardless of
 * platform. Null (the default) keeps the platform choice in TaskList: press on
 * desktop, long-press on touch. Desktop UI tests provide [DragGestureDetector.LongPress]
 * to exercise the touch contract without a touch device.
 *
 * HISTORY: this file used to hold CancellableDragGestureDetector, a wrapper that
 * aborted the gesture coroutine on Escape. It was the second-drag hang
 * (desktop bug 2026-11-29): after one completed drag the wrapper's gesture loop
 * stayed alive and starved every subsequent pointerInput loop on the list - the
 * next drag armed nothing ("DETECT start" then silence, row frozen half-lifted).
 * The Escape-cancel requirement was then retired entirely (Alex 2026-11-29): the
 * library is used raw - no wrapper, no shared control channel, no mid-gesture
 * aborts. Do not reintroduce any of it without proving the second-drag contract
 * still holds (many consecutive drags on one list, split and plain mode).
*/
val LocalTaskDragGestureBase: ProvidableCompositionLocal<DragGestureDetector?> =
    compositionLocalOf { null }
