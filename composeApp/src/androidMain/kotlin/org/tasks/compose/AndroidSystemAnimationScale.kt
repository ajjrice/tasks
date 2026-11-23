package org.tasks.compose

import android.content.Context
import android.provider.Settings
import android.util.Log

/**
 * Writes the device animation scales to 0 while the reduce-animations setting is on, and
 * restores the previously saved values when it is turned off. Compose observes the animator
 * scale live, so the change takes effect without a restart - of this app and, because the
 * setting is device-global, of every other app too. That is the price of the only hook that
 * also stops library-internal animations (drawer settle spring, switch, dropdown fades).
 *
 * Requires the WRITE_SETTINGS special permission (for a debug install:
 * `adb shell pm grant org.tasks android.permission.WRITE_SETTINGS`); without it every write
 * throws SecurityException and the writer logs and no-ops.
 */
class AndroidSystemAnimationScale(private val context: Context) : SystemAnimationScaleWriter {

    override fun applyReducedMotion(reduced: Boolean) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        try {
            if (reduced) {
                if (!prefs.contains(KEY_ANIMATOR)) {
                    prefs.edit()
                        .apply {
                            for ((key, name) in SCALES) {
                                putFloat(key, Settings.Global.getFloat(context.contentResolver, name, 1f))
                            }
                        }
                        .commit()
                }
                for ((_, name) in SCALES) {
                    Settings.Global.putFloat(context.contentResolver, name, 0f)
                }
            } else if (prefs.contains(KEY_ANIMATOR)) {
                for ((key, name) in SCALES) {
                    Settings.Global.putFloat(context.contentResolver, name, prefs.getFloat(key, 1f))
                }
                prefs.edit().clear().apply()
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Writing the global animation scale needs WRITE_SETTINGS; keeping current system scales", e)
        }
    }

    private companion object {
        const val TAG = "SystemAnimationScale"
        const val PREFS = "animation_scale"
        const val KEY_ANIMATOR = "animator"
        const val KEY_TRANSITION = "transition"
        const val KEY_WINDOW = "window"

        val SCALES = listOf(
            KEY_ANIMATOR to Settings.Global.ANIMATOR_DURATION_SCALE,
            KEY_TRANSITION to Settings.Global.TRANSITION_ANIMATION_SCALE,
            KEY_WINDOW to Settings.Global.WINDOW_ANIMATION_SCALE,
        )
    }
}
