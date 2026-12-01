package org.tasks.compose.pickers

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.tasks.data.entity.Task
import org.tasks.time.DateTimeUtils2
import org.tasks.time.millisOfDay
import org.tasks.time.minusDays
import org.tasks.time.plusDays
import org.tasks.time.startOfDay
import org.tasks.time.withMillisOfDay
import java.util.TimeZone

/**
 * Defer shortcuts resolve to hide-until = minute(now + duration), independent
 * of any due date, with a time marker so the exact minute survives. Due-anchored
 * starts keep their day relation and only re-time to now + duration.
 */
class DeferSelectionTest {

    private lateinit var savedZone: TimeZone

    @Before
    fun setUp() {
        savedZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(FIXED_ZONE))
    }

    @After
    fun tearDown() {
        TimeZone.setDefault(savedZone)
    }

    private val today get() = FIXED_DAY.startOfDay()
    private val dueTodayAtNoon get() = today.withMillisOfDay(12 * 60 * 60 * 1000)
    private val ninePm get() = today + 21 * 60 * 60 * 1000L
    private val nineFifteenPmMs get() = 21 * 60 * 60_000 + 15 * 60_000 + 1_000

    private fun resolvedMinutes(now: Long, minutes: Int): Long {
        val (day, time) = deferSelection(now, minutes)
        return resolveStartDate(StartDate.Absolute(day), time, dueDate = 0)
    }

    @Test
    fun deferResolvesToNowPlusDuration() {
        val now = DateTimeUtils2.currentTimeMillis()
        val resolved = resolvedMinutes(now, 30)
        // Minute-flooring loses at most a minute; marker adds a second.
        assertTrue(
            "resolved=$resolved expected≈${now + 30 * 60_000L}",
            resolved in (now + 30 * 60_000L - 60_000L)..(now + 30 * 60_000L + 2_000L),
        )
    }

    @Test
    fun deferCarriesATimeMarker() {
        val now = DateTimeUtils2.currentTimeMillis()
        val resolved = resolvedMinutes(now, 15)
        assertTrue(Task.hasDueTime(resolved))
    }

    @Test
    fun deferIgnoresTheDueDate() {
        val now = DateTimeUtils2.currentTimeMillis()
        val (day, time) = deferSelection(now, 60)
        assertEquals(
            resolvedMinutes(now, 60),
            resolveStartDate(StartDate.Absolute(day), time, dueDate = now.plusDays(9)),
        )
    }

    @Test
    fun deferAcrossMidnightLandsOnTheNextDay() {
        val late = today + 23 * 60 * 60 * 1000 + 50 * 60_000L
        val (day, time) = deferSelection(late, 30)
        assertEquals(today.plusDays(1), day)
        assertEquals(20 * 60_000 + 1_000, time)
        val resolved = resolveStartDate(StartDate.Absolute(day), time, dueDate = 0)
        assertEquals(day + 20 * 60_000L + 1_000L, resolved)
    }

    @Test
    fun deferSelectionRoundTripsThroughStartDateSelection() {
        val now = DateTimeUtils2.currentTimeMillis()
        val (day, time) = deferSelection(now, 120)
        val resolved = resolveStartDate(StartDate.Absolute(day), time, dueDate = 0)
        val selection = startDateSelection(resolved, dueDate = 0)
        assertEquals(StartDate.Absolute(resolved.startOfDay()), selection.day)
        assertEquals(resolved.millisOfDay, selection.time)
    }

    @Test
    fun durationsCoverFifteenMinutesToEightHours() {
        assertEquals(listOf(15, 30, 60, 120, 240, 480), DEFER_DURATIONS_MIN)
    }

    @Test
    fun dueAnchoredStartKeepsItsDayRelationAndTakesTheNewTime() {
        // Due today, start = due date, now 9pm, defer 15m -> still "due date",
        // time 21:15. Recurrence shifts hideUntil with the due date, so every
        // future occurrence starts at due + 21:15.
        val (day, time) = deferSelectionFor(ninePm, 15, DUE_DATE, dueTodayAtNoon)
        assertEquals(DUE_DATE, day)
        assertEquals(nineFifteenPmMs, time)
        assertEquals(
            today + nineFifteenPmMs,
            resolveStartDate(StartDate.DueDate, time, dueTodayAtNoon),
        )
    }

    @Test
    fun dayBeforeDueStartKeepsItsOffsetAndTakesTheNewTime() {
        val dueTomorrow = today.plusDays(1).withMillisOfDay(12 * 60 * 60 * 1000)
        val (day, time) = deferSelectionFor(ninePm, 15, DAY_BEFORE_DUE, dueTomorrow)
        assertEquals(DAY_BEFORE_DUE, day)
        assertEquals(nineFifteenPmMs, time)
        // Resolves to today 21:15 - in the future, so the task really hides.
        assertTrue(resolveStartDate(StartDate.DayBeforeDue, time, dueTomorrow) > ninePm)
    }

    @Test
    fun overdueDueAnchoredStartFallsBackToAbsolute() {
        // Due yesterday: "due date @ 21:15" would resolve in the past and the
        // task would never hide - fall back to absolute now + duration.
        val dueYesterday = today.minusDays(1).withMillisOfDay(12 * 60 * 60 * 1000)
        val (day, time) = deferSelectionFor(ninePm, 15, DUE_DATE, dueYesterday)
        assertEquals(today, day)
        assertEquals(nineFifteenPmMs, time)
    }

    @Test
    fun defersToAbsoluteWhenThereIsNoDueDate() {
        val (day, time) = deferSelectionFor(ninePm, 15, DUE_DATE, dueDate = 0)
        assertEquals(today, day)
        assertEquals(nineFifteenPmMs, time)
    }

    @Test
    fun absoluteStartDefersAbsolutely() {
        val absDay = today.plusDays(5)
        val (day, time) = deferSelectionFor(ninePm, 15, absDay, dueTodayAtNoon)
        assertEquals(today, day)
        assertEquals(nineFifteenPmMs, time)
    }

    @Test
    fun dueTimeStartDefersAbsolutely() {
        val (day, time) = deferSelectionFor(ninePm, 15, DUE_TIME, dueTodayAtNoon)
        assertEquals(today, day)
        assertEquals(nineFifteenPmMs, time)
    }

    companion object {
        private const val FIXED_ZONE = "America/New_York"
        private const val FIXED_DAY = 1_800_000_000_000L
    }
}
