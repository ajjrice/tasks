package org.tasks.caldav

import org.tasks.caldav.iCalendar.Companion.applyLocal
import org.tasks.caldav.iCalendar.Companion.repeatFrom
import org.tasks.data.createDueDate
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task
import org.tasks.icalendar.VTodo
import org.tasks.icalendar.parseVTodos
import org.tasks.icalendar.serialize
import org.tasks.icalendar.toICalDate
import org.tasks.repeats.Recur
import org.tasks.time.DateTime
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Alex 2026-12-04: even without sync the recurrence must survive rollover, and a
 * server that knows nothing must never be read as "repeat from due date". Rollover
 * transforms the row in place; these pin what a subsequent pull may and may not
 * touch while the rolled-over row is still dirty or the server copy is stale.
 */
class RolloverSyncInteractionTest {
    private val oldDue = createDueDate(Task.URGENCY_SPECIFIC_DAY, DateTime(2026, 11, 27).millis)
    private val newDue = createDueDate(Task.URGENCY_SPECIFIC_DAY, DateTime(2026, 12, 4).millis)
    private val recurrence = "FREQ=WEEKLY"

    @Test
    fun rolledOverRowSurvivesPullOfStaleServerCopyThatKnowsNothing() {
        // Local row after in-place rollover: open, new completion-anchored due date.
        val row = Task(
            dueDate = newDue,
            recurrence = recurrence,
            repeatFrom = Task.RepeatFrom.COMPLETION_DATE,
        )
        // Server copy (and its matching cache) predates the completion: old due,
        // same rule, NO X-TASKS-REPEAT-FROM - legacy writer or pre-fix push.
        val stale = VTodo(due = oldDue.toICalDate(), rRule = Recur.parse(recurrence))

        row.applyRemote(remote = stale, local = stale)

        assertEquals(newDue, row.dueDate, "stale remote due must not clobber the rolled-over date")
        assertEquals(
            Task.RepeatFrom.COMPLETION_DATE,
            row.repeatFrom,
            "absence of server knowledge must not reset the anchor to due-date",
        )
        assertEquals(recurrence, row.recurrence, "an unchanged rule round-trips untouched")
    }

    @Test
    fun pushedRolloverRebuildsOnSecondDeviceWithSettingIntact() {
        val row = Task(
            dueDate = newDue,
            recurrence = recurrence,
            repeatFrom = Task.RepeatFrom.COMPLETION_DATE,
        )
        val vtodo = VTodo()
        vtodo.applyLocal(CaldavTask(calendar = "cal"), row)
        val wire = parseVTodos(vtodo.serialize()).single()

        val other = Task()
        other.applyRemote(wire, local = null)

        assertEquals(newDue, other.dueDate)
        assertEquals(Task.RepeatFrom.COMPLETION_DATE, other.repeatFrom)
        assertEquals(recurrence, other.recurrence)
    }
}
