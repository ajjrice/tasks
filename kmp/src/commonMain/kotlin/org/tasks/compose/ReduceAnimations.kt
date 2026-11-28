package org.tasks.compose

import androidx.compose.runtime.compositionLocalOf

/**
 * The "Reduce animations" setting, published to the whole composition so any composable can drop
 * its non-essential animation without threading a flag through every call site. App sets this once
 * from the preference; everything under it reads [LocalReduceAnimations].
 *
 * Scope: cosmetic fades, slides, and width/colour interpolations. Deliberately NOT applied to the
 * drag-and-drop feedback in the task list (lift elevation, indent cue) - that is interaction, not
 * decoration, and it is what tells the user what the drag is about to do.
 */
val LocalReduceAnimations = compositionLocalOf { false }
