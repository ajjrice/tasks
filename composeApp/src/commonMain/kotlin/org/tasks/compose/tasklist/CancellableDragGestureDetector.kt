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
 * Escape-cancel now rides the plain release path instead: the cancel flag is set
 * immediately, and the library's ordinary onDragStopped handler restores the
 * pre-drag order without committing (see TaskList's dragCancelled branch). The
 * only cost is cosmetic - the lifted row settles on mouse release rather than on
 * the keypress itself.
 */
val LocalTaskDragGestureBase: ProvidableCompositionLocal<DragGestureDetector?> =
    compositionLocalOf { null }
