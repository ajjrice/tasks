package org.tasks.compose

/**
 * Bridges the "Reduce animations" setting to the platform's global animation scale.
 *
 * Compose does not expose the animation scale as a CompositionLocal anymore: it is a
 * coroutine-context element ([androidx.compose.ui.MotionDurationScale]) placed by the window
 * recomposer, whose default implementation follows the system animator-duration scale and
 * reacts to changes of it live. That means per-composition override is not possible, and the
 * only way to also cut built-in animations we do not own - the Material3 drawer settle spring,
 * switch thumbs, dropdown fades - is to write the system setting while the toggle is on and
 * restore the saved values when it is turned off.
 *
 * The Android implementation needs the WRITE_SETTINGS special permission; without it the
 * write is rejected and this degrades to a no-op (the in-app gating still applies to every
 * animation the app itself owns). Platforms without such a setting are no-ops.
 */
interface SystemAnimationScaleWriter {
    fun applyReducedMotion(reduced: Boolean)
}

class NoopSystemAnimationScale : SystemAnimationScaleWriter {
    override fun applyReducedMotion(reduced: Boolean) = Unit
}
