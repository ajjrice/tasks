package org.tasks.kmp.org.tasks.time

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Live, app-global date/time display flags.
 *
 * Seeded from [org.tasks.preferences.TasksPreferences] at startup and kept in
 * sync by collecting the preference flows (see CoreModule). [DateFormatter]
 * reads these at format time, so every surface that formats through the
 * formatter picks up toggles without plumbing changes; composables keyed on
 * these flows (see rememberDateFormatter) recompose live.
 */
object DateFormatPreferences {
    /** Append relative delta suffixes: "Tomorrow (+1d)", "(-2h)", "(-45d)". */
    val timeBlindLabels = MutableStateFlow(false)

    /** Force absolute dates instead of relative day names. */
    val alwaysDisplayFullDate = MutableStateFlow(false)
}
