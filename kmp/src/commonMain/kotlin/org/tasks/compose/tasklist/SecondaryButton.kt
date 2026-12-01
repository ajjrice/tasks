package org.tasks.compose.tasklist

import androidx.compose.ui.input.pointer.PointerEvent

/**
 * True when this pointer event was delivered by the mouse's secondary (right) button.
 *
 * Desktop/iOS-only in practice: skiko's [PointerEvent] carries the button identity, while
 * Android's shared PointerEvent surface does not name it at all (commonMain cannot read
 * `.button` — verified against compose-multiplatform 1.12.2), so the touch actuals report
 * false. Touch affordances (long-press) stay the trigger there.
 */
internal expect val PointerEvent.isSecondaryButton: Boolean
