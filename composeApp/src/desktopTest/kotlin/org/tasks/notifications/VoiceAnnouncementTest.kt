package org.tasks.notifications

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class VoiceAnnouncementTest {

    private fun stamp(y: Int, mo: Int, d: Int, h: Int, min: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(y, mo - 1, d, h, min)
        }.timeInMillis

    @Test
    fun `12-hour clock with ordinal day and month name`() {
        val prefix = VoiceAnnouncement.clockPrefix(
            stamp(2027, 1, 3, 17, 45),
            is24HourFormat = false,
            calendar = Calendar.getInstance(Locale.UK),
        )
        assertEquals("It's 5:45 PM on the 3rd of January", prefix)
    }

    @Test
    fun `24-hour clock`() {
        val prefix = VoiceAnnouncement.clockPrefix(
            stamp(2027, 1, 3, 17, 45),
            is24HourFormat = true,
            calendar = Calendar.getInstance(Locale.UK),
        )
        assertEquals("It's 17:45 on the 3rd of January", prefix)
    }

    @Test
    fun `midnight and noon render as 12 in 12-hour mode`() {
        val uk = Calendar.getInstance(Locale.UK)
        assertEquals(
            "It's 12:00 AM on the 1st of March",
            VoiceAnnouncement.clockPrefix(stamp(2027, 3, 1, 0, 0), false, uk),
        )
        assertEquals(
            "It's 12:00 PM on the 22nd of December",
            VoiceAnnouncement.clockPrefix(stamp(2027, 12, 22, 12, 0), false, uk),
        )
    }

    @Test
    fun `ordinal suffixes cover the st nd rd th and teens exceptions`() {
        assertEquals(listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "23rd", "31st"),
            listOf(1, 2, 3, 4, 11, 12, 13, 21, 22, 23, 31).map { VoiceAnnouncement.ordinal(it) })
    }
}
