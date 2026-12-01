package org.tasks.compose.drawer

import androidx.compose.ui.input.pointer.PointerEvent

/**
 * True while Ctrl or the platform primary modifier (Cmd on macOS) is held for this pointer
 * event. Desktop-only in practice: the skiko/desktop actual reads the real modifier state,
 * Android and iOS report false - there is no ctrl-click workflow under touch, and the split
 * drawer contract there stays a plain tap (SPEC-split-screen-lists.md, P1/P4).
 *
 * The API split is why this is expect/actual rather than a direct read: compose-multiplatform
 * 1.12.2 exposes keyboard modifiers only on the skiko [PointerEvent] (the desktop jar carries
 * PointerKeyboardModifiers/isCtrlPressed; the shared surface does not), so commonMain cannot
 * name the property at all.
 */
internal expect val PointerEvent.ctrlOrMetaDown: Boolean
