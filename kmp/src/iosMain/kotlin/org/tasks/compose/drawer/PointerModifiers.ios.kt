package org.tasks.compose.drawer

import androidx.compose.ui.input.pointer.PointerEvent

// Touch platform: no ctrl-click workflow; the split drawer contract stays a plain tap.
internal actual val PointerEvent.ctrlOrMetaDown: Boolean
    get() = false
