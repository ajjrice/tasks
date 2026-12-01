package org.tasks.compose.pickers

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.tasks.data.entity.Task
import org.tasks.time.DateTimeUtils2
import org.tasks.time.millisOfDay
import org.tasks.time.plusDays
import org.tasks.time.startOfDay
import org.tasks.time.startOfMinute
import java.util.TimeZone

/**
 * Defer shortcuts resolve to hide-until = minute(now + duration), independent
 * of any due date, with a time marker so the exact minute survives.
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
        val late = FIXED_DAY.startOfDay() + 23 * 60 * 60 * 1000 + 50 * 60_000L
        val (day, time) = deferSelection(late, 30)
        assertEquals(FIXED_DAY.startOfDay().plusDays(1), day)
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

    companion object {
        private const val FIXED_ZONE = "America/New_York"
        private const val FIXED_DAY = 1_800_000_000_000L
    }
}
