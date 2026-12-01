package org.tasks.time

import org.tasks.data.entity.Task.Companion.hasDueTime
import org.tasks.kmp.org.tasks.time.DateFormatPreferences
import org.tasks.kmp.org.tasks.time.DateFormatter
import org.tasks.kmp.org.tasks.time.PlatformDateFormatter
import org.tasks.kmp.org.tasks.time.RelativeDayStrings
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DateFormatterTimeBlindTest {

    // Built with literals (not RelativeDayStrings.load()) so the test stays
    // pure-JVM: load() touches compose resources, which pull skiko natives
    // that the headless jvmTest fork cannot load.
    private val strings = RelativeDayStrings(
        today = "Today",
        todayLowercase = "today",
        tomorrow = "Tomorrow",
        tomorrowAbbrev = "Tmrw",
        tomorrowLowercase = "tomorrow",
        tomorrowAbbrevLowercase = "tmrw",
        yesterday = "Yesterday",
        yesterdayAbbrev = "Yest",
        yesterdayLowercase = "yesterday",
        yesterdayAbbrevLowercase = "yest",
    )
    private val formatter = DateFormatter(strings, PlatformDateFormatter(), is24HourFormat = true)
    private val now: Long
        get() = DateTimeUtils2.currentTimeMillis()

    // The clock is pinned to 12:00 today for every test: the time-delta
    // assertions anchor on "now" (exact diffs), while +/-3h offsets must also
    // stay on the same calendar day. Running unfixed, the suite failed after
    // 21:00 local, where now + 3h is already tomorrow.
    @BeforeTest
    fun fixClockToNoon() {
        DateTimeUtils2.setCurrentMillisFixed(
            DateTimeUtils2.currentTimeMillis().startOfDay() + 12 * 3_600_000L
        )
    }

    @AfterTest
    fun resetFlags() {
        DateTimeUtils2.setCurrentMillisSystem()
        DateFormatPreferences.timeBlindLabels.value = false
        DateFormatPreferences.alwaysDisplayFullDate.value = false
    }

    private fun day(offsetDays: Int) = now.startOfDay().plusDays(offsetDays)

    /** Minute-aligned timestamp with a due-time flag (Task.hasDueTime: dueDate % 60000 > 0). */
    private fun timed(offsetMs: Long) = now - now % 60_000L + offsetMs + 1_234L

    @Test
    fun `off by default keeps existing behavior`() {
        assertEquals(strings.today, formatter.relativeDay(day(0)))
        assertEquals(strings.tomorrowAbbrev, formatter.relativeDay(day(1)))
        assertFalse(formatter.relativeDateTime(timed(3 * 3_600_000L)).contains("("))
    }

    @Test
    fun `today has no day suffix`() {
        DateFormatPreferences.timeBlindLabels.value = true
        assertEquals(strings.today, formatter.relativeDay(day(0)))
    }

    @Test
    fun `nearby days get day deltas`() {
        DateFormatPreferences.timeBlindLabels.value = true
        // relativeDay defaults to MEDIUM style, which is the abbreviated form
        assertEquals(strings.tomorrowAbbrev + " (+1d)", formatter.relativeDay(day(1)))
        assertEquals(strings.yesterdayAbbrev + " (-1d)", formatter.relativeDay(day(-1)))
    }

    @Test
    fun `full-date fallbacks also get day deltas`() {
        DateFormatPreferences.timeBlindLabels.value = true
        assertTrue(formatter.relativeDay(day(40)).endsWith(" (+40d)"))
        assertTrue(formatter.relativeDay(day(-45)).endsWith(" (-45d)"))
    }

    @Test
    fun `same-day timed dates get time deltas`() {
        DateFormatPreferences.timeBlindLabels.value = true
        assertTrue(formatter.relativeDateTime(timed(3 * 3_600_000L)).endsWith(" (+3h)"))
        assertTrue(formatter.relativeDateTime(timed(-2 * 3_600_000L)).endsWith(" (-2h)"))
        assertTrue(formatter.relativeDateTime(timed(45 * 60_000L)).endsWith(" (+45m)"))
        assertTrue(formatter.relativeDateTime(timed(-15 * 60_000L)).endsWith(" (-15m)"))
    }

    @Test
    fun `timed dates beyond today get day deltas`() {
        DateFormatPreferences.timeBlindLabels.value = true
        val date = day(2) + 14 * 3_600_000L + 1_234L
        assertTrue(hasDueTime(date))
        assertTrue(formatter.relativeDateTime(date).endsWith(" (+2d)"))
    }

    @Test
    fun `full date flag forces absolute dates`() {
        DateFormatPreferences.alwaysDisplayFullDate.value = true
        val today = formatter.relativeDay(day(0))
        assertFalse(today.contains(strings.today))
        assertFalse(today.contains("("))
    }

    @Test
    fun `both flags combine absolute date with delta`() {
        DateFormatPreferences.alwaysDisplayFullDate.value = true
        DateFormatPreferences.timeBlindLabels.value = true
        val date = formatter.relativeDay(day(40))
        assertFalse(date.contains(strings.today))
        assertTrue(date.endsWith(" (+40d)"))
    }
}
