package org.tasks.compose.pickers

import org.tasks.time.millisOfDay
import org.tasks.time.startOfDay
import org.tasks.time.startOfMinute

/**
 * Durations (minutes) offered by the defer shortcuts. Deferring sets the start
 * date (hide-until) to now + duration, hiding the task as "unstarted" until
 * then without touching the due date.
 */
val DEFER_DURATIONS_MIN = listOf(15, 30, 60, 120, 240, 480)

/** Marker stamped into the milliseconds field so the value carries a time. */
private const val TIME_MARKER_MS = 1000L

/**
 * Day + marked time-of-day for TaskEditViewModel.setStartDate, resolving to
 * minute(now + minutes) - the exact instant the task should reappear. The
 * +1s marker mirrors what the manual start-date picker stores for timed
 * starts, so defers round-trip through startDateSelection unchanged.
 */
fun deferSelection(now: Long, minutes: Int): Pair<Long, Int> {
    val target = (now + minutes * 60_000L).startOfMinute() + TIME_MARKER_MS
    return target.startOfDay() to target.millisOfDay
}
