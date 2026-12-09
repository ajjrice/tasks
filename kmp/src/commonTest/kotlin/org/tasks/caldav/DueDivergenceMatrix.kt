package org.tasks.caldav

import org.tasks.caldav.iCalendar.Companion.applyLocal
import org.tasks.data.createDueDate
import org.tasks.data.createHideUntil
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task
import org.tasks.icalendar.VTodo
import org.tasks.icalendar.parseVTodos
import org.tasks.icalendar.serialize
import org.tasks.time.DateTime
import org.tasks.time.startOfDay
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * SPEC-due-divergence. The PM self-care incident (2026-12-09): a row with a
 * date-only due and a timed hideUntil round-trips through the wire as
 * TZID-midnight DUE, which the reader canonicalizes to 00:00:01 — the
 * exact-equality guard read that representation artifact as a local edit and
 * rejected every remote due change, then marked the row synced. These cases
 * pin the canonical guards: what a device must adopt, what it must keep, and
 * that adoption never rewrites the row's own date semantics.
 */
object DueDivergenceMatrix {

    class Shape(
        val name: String,
        val due: Long,
        val hide: Long,
        /** Due another device pushes (same kind, +3 days). */
        val remoteDue: Long,
    )

    private val DUE_NONE = 0L
    private val DUE_DAY get() = createDueDate(Task.URGENCY_SPECIFIC_DAY, DateTime(2026, 11, 29).millis)
    private val DUE_TIME get() = createDueDate(
        Task.URGENCY_SPECIFIC_DAY_TIME,
        DateTime(2026, 11, 29, 9, 30).millis,
    )
    private val REMOTE_DAY get() = createDueDate(Task.URGENCY_SPECIFIC_DAY, DateTime(2026, 12, 2).millis)
    private val REMOTE_TIME get() = createDueDate(
        Task.URGENCY_SPECIFIC_DAY_TIME,
        DateTime(2026, 12, 2, 9, 30).millis,
    )
    private val HIDE_NONE = 0L
    private val HIDE_DAY get() = DateTime(2026, 11, 29).millis.startOfDay()
    private val HIDE_TIME get() = Task().createHideUntil(
        Task.HIDE_UNTIL_SPECIFIC_DAY_TIME,
        DateTime(2026, 11, 29, 9, 0).millis,
    )

    private fun row(due: Long, hide: Long) = Task(
        title = "P/ PM Self Care Checklist",
        creationDate = DateMergeMatrix.NOW,
        modificationDate = DateMergeMatrix.NOW,
        dueDate = due,
        hideUntil = hide,
    )

    private fun shapes(): List<Shape> = listOf(
        Shape("no-due/no-hide", DUE_NONE, HIDE_NONE, REMOTE_DAY),
        Shape("no-due/date-hide", DUE_NONE, HIDE_DAY, REMOTE_DAY),
        Shape("no-due/timed-hide (PM checklist gaining a due)", DUE_NONE, HIDE_TIME, REMOTE_DAY),
        Shape("date-due/no-hide", DUE_DAY, HIDE_NONE, REMOTE_DAY),
        Shape("date-due/date-hide", DUE_DAY, HIDE_DAY, REMOTE_DAY),
        Shape("date-due/timed-hide (PM checklist)", DUE_DAY, HIDE_TIME, REMOTE_DAY),
        Shape("date-due/hide-equals-due", DUE_DAY, DUE_DAY, REMOTE_DAY),
        Shape("timed-due/no-hide", DUE_TIME, HIDE_NONE, REMOTE_TIME),
        Shape("timed-due/date-hide", DUE_TIME, HIDE_DAY, REMOTE_TIME),
        Shape("timed-due/timed-hide", DUE_TIME, HIDE_TIME, REMOTE_TIME),
        Shape("timed-due/hide-equals-due", DUE_TIME, DUE_TIME, REMOTE_TIME),
    )

    private fun wire(task: Task): String =
        VTodo(uid = "u").apply { applyLocal(CaldavTask(calendar = "c"), task) }.serialize()

    private fun copy(task: Task): VTodo = parseVTodos(wire(task)).single()

    fun unchangedPullIsALiteralNoOp() = DateMergeMatrix.frozen {
        for (shape in shapes()) {
            val task = row(shape.due, shape.hide)
            repeat(3) {
                task.applyRemote(copy(task), copy(task))
                assertEquals(shape.due, task.dueDate, "${shape.name}: pull #${it + 1} rewrote due")
                assertEquals(shape.hide, task.hideUntil, "${shape.name}: pull #${it + 1} rewrote hideUntil")
            }
        }
    }

    fun remoteDueChangeIsAdoptedOnEveryRowShape() = DateMergeMatrix.frozen {
        for (shape in shapes()) {
            val task = row(shape.due, shape.hide)
            val base = copy(task)
            val remote = copy(task.copy(dueDate = shape.remoteDue))
            task.applyRemote(remote, base)
            assertEquals(shape.remoteDue, task.dueDate, "${shape.name}: remote due change not adopted")
        }
    }

    fun remoteDueChangeKeepsRowDateSemantics() = DateMergeMatrix.frozen {
        val timedRow = row(DUE_TIME, HIDE_TIME)
        timedRow.applyRemote(copy(timedRow.copy(dueDate = REMOTE_TIME)), copy(timedRow))
        assertEquals(REMOTE_TIME, timedRow.dueDate)
        assertTrue(timedRow.hasDueTime(), "timed row must stay timed")

        val dayRow = row(DUE_DAY, HIDE_TIME)
        dayRow.applyRemote(copy(dayRow.copy(dueDate = REMOTE_DAY)), copy(dayRow))
        assertEquals(REMOTE_DAY, dayRow.dueDate)
        assertTrue(!dayRow.hasDueTime(), "date-only row must stay date-only (seconds == 0)")
    }

    fun localDueEditKeepsLocalAgainstRemoteChange() = DateMergeMatrix.frozen {
        val localDue = createDueDate(Task.URGENCY_SPECIFIC_DAY, DateTime(2026, 11, 25).millis)
        for (shape in shapes().filter { it.due != DUE_NONE }) {
            val base = row(shape.due, shape.hide)
            val localEdited = base.copy(dueDate = localDue)
            val remote = copy(base.copy(dueDate = shape.remoteDue))
            localEdited.applyRemote(remote, copy(base))
            assertEquals(localDue, localEdited.dueDate, "${shape.name}: genuine local edit must win")
        }
    }

    fun remoteHideUntilChangeIsAdoptedAndGuardsHold() = DateMergeMatrix.frozen {
        // Date-only hide moved earlier: adopted.
        val dayRow = row(DUE_DAY, HIDE_DAY)
        val newHide = DateTime(2026, 11, 25).millis.startOfDay()
        dayRow.applyRemote(copy(dayRow.copy(hideUntil = newHide)), copy(dayRow))
        assertEquals(newHide, dayRow.hideUntil, "remote hideUntil change not adopted")

        // Timed hide moved earlier: adopted at minute precision, :01 kept.
        val timedRow = row(DUE_DAY, HIDE_TIME)
        val newTimed = timedRow.createHideUntil(
            Task.HIDE_UNTIL_SPECIFIC_DAY_TIME,
            DateTime(2026, 11, 25, 9, 0).millis,
        )
        timedRow.applyRemote(copy(timedRow.copy(hideUntil = newTimed)), copy(timedRow))
        assertEquals(newTimed, timedRow.hideUntil, "remote timed hideUntil not adopted")

        // Local hide edit survives a concurrent remote hide edit.
        val base = row(DUE_DAY, HIDE_DAY)
        val localHide = DateTime(2026, 11, 20).millis.startOfDay()
        val local = base.copy(hideUntil = localHide)
        local.applyRemote(copy(base.copy(hideUntil = newHide)), copy(base))
        assertEquals(localHide, local.hideUntil, "local hide must win")
    }

    fun sameDayRepresentationFlipIsInvisible() = DateMergeMatrix.frozen {
        // Another client rewrites our noon date-only due as VALUE=DATE for the
        // same day, and our base copy carries the TZID-midnight form: the
        // row's exact value must survive the pull untouched.
        val task = row(DUE_DAY, HIDE_NONE) // allDay -> VALUE=DATE on the wire
        val base = copy(row(DUE_DAY, HIDE_TIME)) // TZID-midnight form
        task.applyRemote(copy(task), base)
        assertEquals(DUE_DAY, task.dueDate, "same-day representation flip must not move the row")
    }
}
