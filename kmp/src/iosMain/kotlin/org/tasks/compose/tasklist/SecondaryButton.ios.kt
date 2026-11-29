package org.tasks.compose.tasklist

import androidx.compose.ui.input.pointer.PointerEvent

// Touch platform: no secondary button; long-press is the context-menu affordance there.
internal actual val PointerEvent.isSecondaryButton: Boolean
    get() = false
