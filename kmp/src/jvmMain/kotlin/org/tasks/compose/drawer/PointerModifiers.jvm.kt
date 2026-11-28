package org.tasks.compose.drawer

import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed

// Desktop: the skiko PointerEvent carries the keyboard modifier mask with every pointer
// event (verified against org.jetbrains.compose.ui:ui-desktop:1.12.2). Ctrl on any desktop,
// Cmd on macOS - either selects the split role of a drawer click.
internal actual val PointerEvent.ctrlOrMetaDown: Boolean
    get() = keyboardModifiers.isCtrlPressed || keyboardModifiers.isMetaPressed
