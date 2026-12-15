package org.tasks.icalendar

import java.time.ZonedDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.tasks.caldav.applyRemote
import org.tasks.data.entity.Task

/**
 * Repro from live NC Eval trial (FP5 -> Nextcloud -> Mac, 2026-12-11 17:02):
 * a fresh VTODO authored by tasks.org-on-Android via DAVx5 with a TIMED due
 * (DUE;TZID=Europe/London:20261211T170201) was ingested on the Mac as an
 * ALL-DAY due at local noon. Fresh ingest must adopt the wire semantics.
 */
class NcFreshIngestTimedDueTest {

    private val ics = buildString {
        append("BEGIN:VCALENDAR\r\n")
        append("VERSION:2.0\r\n")
        append("PRODID:DAVx5/4.5.22-ose ical4j/4.4.0 (org.tasks)\r\n")
        append("BEGIN:VTIMEZONE\r\n")
        append("TZID:Europe/London\r\n")
        append("BEGIN:STANDARD\r\nTZNAME:GMT\r\nTZOFFSETFROM:+0100\r\nTZOFFSETTO:+0000\r\n")
        append("DTSTART:19961027T020000\r\nRRULE:FREQ=YEARLY;BYMONTH=10;BYDAY=-1SU\r\n")
        append("END:STANDARD\r\n")
        append("BEGIN:DAYLIGHT\r\nTZNAME:BST\r\nTZOFFSETFROM:+0000\r\nTZOFFSETTO:+0100\r\n")
        append("DTSTART:19810329T010000\r\nRRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU\r\n")
        append("END:DAYLIGHT\r\n")
        append("END:VTIMEZONE\r\n")
        append("BEGIN:VTODO\r\n")
        append("UID:2351472747897723548\r\n")
        append("SUMMARY:test\r\n")
        append("DTSTAMP:20261211T170226Z\r\n")
        append("SEQUENCE:3\r\n")
        append("DTSTART;TZID=Europe/London:20261211T170200\r\n")
        append("DUE;TZID=Europe/London:20261211T170201\r\n")
        append("STATUS:NEEDS-ACTION\r\n")
        append("RRULE:FREQ=MINUTELY\r\n")
        append("X-TASKS-REPEAT-FROM:1\r\n")
        append("BEGIN:VALARM\r\nTRIGGER;RELATED=START:PT0S\r\nACTION:DISPLAY\r\n")
        append("DESCRIPTION:Default Tasks.org description\r\nEND:VALARM\r\n")
        append("END:VTODO\r\n")
        append("END:VCALENDAR\r\n")
    }

    private val expectedMillis: Long =
        ZonedDateTime.of(2026, 12, 11, 17, 2, 1, 0, ZoneId.of("Europe/London")).toInstant().toEpochMilli()

    @Test
    fun parseKeepsTimedDue() {
        val vtodos = parseVTodos(ics)
        assertTrue(vtodos.isNotEmpty(), "parse produced nothing")
        val due = vtodos.first().due
        println("parsed due class=${due?.let { it::class.simpleName }} value=$due")
        assertTrue(due is ICalDate.DateTime, "DUE with TZID parsed as ${due?.let { it::class.simpleName }} (expected DateTime)")
        if (due is ICalDate.DateTime) assertEquals(expectedMillis, due.millis, "parsed instant differs from wire instant")
    }

    @Test
    fun freshIngestPreservesTimedDue() {
        val vtodo = parseVTodos(ics).first()
        val task = Task().apply { id = 1 }
        task.applyRemote(vtodo, null)
        println("ingested dueDate=${task.dueDate} hideUntil=${task.hideUntil}")
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = task.dueDate }
        val collapsedToNoon = cal.get(java.util.Calendar.HOUR_OF_DAY) == 12 &&
            cal.get(java.util.Calendar.MINUTE) == 0 && cal.get(java.util.Calendar.SECOND) == 0
        assertTrue(!collapsedToNoon, "fresh ingest collapsed timed due to local noon: ${task.dueDate}")
        assertEquals(expectedMillis, task.dueDate, "fresh ingest must adopt wire instant exactly")
    }
}
