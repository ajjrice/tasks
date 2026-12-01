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

/**
 * Defer honouring the current start-date selection. Due-anchored starts
 * (due date / day before / week before due) keep their day relation and only
 * take the new time-of-day, so the task re-appears at now + duration AND
 * every future recurrence starts at due + that time (recurrence shifts
 * hideUntil with the due date, preserving the time of day). When the resolved
 * relative start is not in the future (overdue task, missing due date) or the
 * start is absolute / due-time / unset, the defer is absolute now + duration.
 */
fun deferSelectionFor(
    now: Long,
    minutes: Int,
    startDay: Long,
    dueDate: Long,
): Pair<Long, Int> {
    val absolute = deferSelection(now, minutes)
    val day = startDayOf(startDay)
    if (day != StartDate.DueDate && day != StartDate.DayBeforeDue && day != StartDate.WeekBeforeDue) {
        return absolute
    }
    val resolved = resolveStartDate(day, absolute.second, dueDate)
    return if (dueDate > 0 && resolved > now) {
        day.toStartDay() to absolute.second
    } else {
        absolute
    }
}
