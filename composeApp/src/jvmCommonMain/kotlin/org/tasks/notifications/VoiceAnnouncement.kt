package org.tasks.notifications

import java.util.Calendar
import java.util.Locale

/**
 * Spoken clock/date preamble for reminder bursts (SPEC-voice-ordering.md
 * extension): "It's 5:45 PM on the third of January". Built as plain text; the
 * engine reads ordinals ("3rd" -> "third") and month names naturally, so the
 * day is emitted as an ordinal numeral and the month in long form.
 */
object VoiceAnnouncement {

    private val MONTHS = arrayOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    fun clockPrefix(
        timeMillis: Long,
        is24HourFormat: Boolean,
        calendar: Calendar = Calendar.getInstance(),
    ): String {
        calendar.timeInMillis = timeMillis
        val hour24 = calendar.get(Calendar.HOUR_OF_DAY)
        val minute = calendar.get(Calendar.MINUTE)
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val month = MONTHS[calendar.get(Calendar.MONTH)]
        val time = if (is24HourFormat) {
            String.format(Locale.getDefault(), "%02d:%02d", hour24, minute)
        } else {
            val amPm = if (hour24 < 12) "AM" else "PM"
            val hour12 = when (hour24 % 12) {
                0 -> 12
                else -> hour24 % 12
            }
            String.format(Locale.getDefault(), "%d:%02d %s", hour12, minute, amPm)
        }
        return "It's $time on the ${ordinal(day)} of $month"
    }

    internal fun ordinal(day: Int): String {
        val suffix = if (day in 11..13) "th" else when (day % 10) {
            1 -> "st"
            2 -> "nd"
            3 -> "rd"
            else -> "th"
        }
        return "$day$suffix"
    }
}
