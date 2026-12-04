package org.tasks.caldav

import org.tasks.caldav.iCalendar.Companion.applyLocal
import org.tasks.caldav.iCalendar.Companion.fromVtodo
import org.tasks.caldav.iCalendar.Companion.repeatFrom
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task
import org.tasks.icalendar.VTodo
import org.tasks.icalendar.parseVTodos
import org.tasks.icalendar.serialize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RepeatFromSyncTest {
    @Test
    fun propertySurvivesAnIcsParseWriteParseCycle() {
        val ics =
            "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//E//EN\r\n" +
                "BEGIN:VTODO\r\nUID:uuid-1\r\nSUMMARY:Water plants\r\n" +
                "X-TASKS-REPEAT-FROM:1\r\n" +
                "END:VTODO\r\nEND:VCALENDAR\r\n"

        val once = fromVtodo(ics)!!
        assertEquals(1, once.repeatFrom)

        val twice = parseVTodos(once.serialize()).single()
        assertEquals(1, twice.repeatFrom)
    }

    @Test
    fun applyLocalWritesPropertyAndMergeReadsItBack() {
        val task = Task().apply { repeatFrom = Task.RepeatFrom.COMPLETION_DATE }
        val vtodo = VTodo()
        vtodo.applyLocal(CaldavTask(calendar = "cal"), task)
        assertEquals(1, vtodo.repeatFrom)

        val incoming = Task()
        incoming.applyRemote(vtodo, local = null)
        assertEquals(Task.RepeatFrom.COMPLETION_DATE, incoming.repeatFrom)

        val outgoing = VTodo()
        outgoing.applyLocal(CaldavTask(calendar = "cal"), incoming)
        assertEquals(1, outgoing.repeatFrom)
        parseVTodos(outgoing.serialize()).single()
    }

    @Test
    fun dueDateSettingIsExplicitlySerialized() {
        val task = Task().apply { repeatFrom = Task.RepeatFrom.DUE_DATE }
        val vtodo = VTodo()
        vtodo.applyLocal(CaldavTask(calendar = "cal"), task)
        assertEquals(0, vtodo.repeatFrom)
    }

    @Test
    fun absentPropertyOnFreshRowKeepsDefault() {
        val ics =
            "BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//E//EN\r\n" +
                "BEGIN:VTODO\r\nUID:uuid-2\r\nSUMMARY:Legacy item\r\nEND:VTODO\r\nEND:VCALENDAR\r\n"

        val vtodo = fromVtodo(ics)!!
        assertNull(vtodo.repeatFrom)

        val incoming = Task()
        incoming.applyRemote(vtodo, local = null)
        assertEquals(Task.RepeatFrom.DUE_DATE, incoming.repeatFrom)
    }

    @Test
    fun absentRemotePropertyNeverResetsLocalCompletionSetting() {
        // Server copy predates the property (or was written by another client): the
        // local repeat-from-completion choice must survive the pull untouched.
        val remote = VTodo() // no X-TASKS-REPEAT-FROM
        val cached = VTodo()
        val row = Task().apply { repeatFrom = Task.RepeatFrom.COMPLETION_DATE }
        row.applyRemote(remote, cached)
        assertEquals(Task.RepeatFrom.COMPLETION_DATE, row.repeatFrom)
    }

    @Test
    fun firstPropagationLandsWhenCachedCopyLacksPropertyAndTaskIsUnset() {
        // Regression twin of the 2026-12-01 projectRules bug: setting repeat-from-
        // completion on device A must reach device B even when B's cached VTODO
        // predates the property.
        val cached = VTodo() // absent -> null -> normalized to 0 == unset row
        val incoming = Task() // repeatFrom defaults to DUE_DATE
        incoming.applyRemote(vtodoWithRepeatFrom(1), cached)
        assertEquals(Task.RepeatFrom.COMPLETION_DATE, incoming.repeatFrom)
    }

    @Test
    fun localEditWinsWhenCachedCopyNoLongerMatchesRow() {
        // Cached push said due-date; user then switched the row to completion-date
        // locally. A stale remote copy must not clobber the local edit.
        val row = Task().apply { repeatFrom = Task.RepeatFrom.COMPLETION_DATE }
        row.applyRemote(vtodoWithRepeatFrom(0), vtodoWithRepeatFrom(0))
        assertEquals(Task.RepeatFrom.COMPLETION_DATE, row.repeatFrom)
    }

    @Test
    fun remoteChangeLandsWhenLocalCopyMatchesRow() {
        val row = Task().apply { repeatFrom = Task.RepeatFrom.DUE_DATE }
        row.applyRemote(vtodoWithRepeatFrom(1), vtodoWithRepeatFrom(0))
        assertEquals(Task.RepeatFrom.COMPLETION_DATE, row.repeatFrom)
    }

    private fun vtodoWithRepeatFrom(value: Int): VTodo =
        VTodo().also { it.repeatFrom = value }
}
