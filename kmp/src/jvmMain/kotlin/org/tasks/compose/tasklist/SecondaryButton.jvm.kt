package org.tasks.compose.tasklist

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEvent

// Desktop: skiko's PointerEvent names the button that produced the event (verified against
// org.jetbrains.compose.ui:ui-desktop:1.12.2 — PointerEvent.button / PointerButton.Secondary).
@OptIn(ExperimentalComposeUiApi::class)
internal actual val PointerEvent.isSecondaryButton: Boolean
    get() = button == PointerButton.Secondary
