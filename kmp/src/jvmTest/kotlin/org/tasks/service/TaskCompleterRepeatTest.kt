package org.tasks.service

import com.todoroo.astrid.alarms.AlarmService
import com.todoroo.astrid.repeats.RepeatTaskHelper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.stub
import org.mockito.kotlin.wheneverBlocking
import org.tasks.DatabaseTest
import org.tasks.data.TaskSaver
import org.tasks.data.entity.Alarm
import org.tasks.data.entity.Task
import org.tasks.time.DateTimeUtils2
import org.tasks.time.endOfDay
import org.tasks.time.startOfDay

/**
 * Completion-cascade tests with the REAL RepeatTaskHelper — the matrix rows of
 * SPEC-recurring-checklists that TaskCompleterTest (mocked repeater) could
 * never see. Clock pinned to local noon so date-math is unambiguous.
 */
class TaskCompleterRepeatTest : DatabaseTest() {
    private val taskDao = db.taskDao()

    private val taskSaver = TaskSaver(
        taskDao = taskDao,
        refreshBroadcaster = mock(),
        notifier = mock(),
        locationService = mock(),
        timerPlugin = mock(),
        backgroundWork = mock(),
        caldavDao = db.caldavDao(),
    )

    private val alarmService = mock<AlarmService>()

    private val completer = TaskCompleter(
        taskDao = taskDao,
        taskSaver = taskSaver,
        notifier = mock(),
        refreshBroadcaster = mock(),
        repeatTaskHelper = RepeatTaskHelper(mock(), alarmService, taskSaver),
        caldavDao = db.caldavDao(),
        calendarHelper = mock(),
        completionDao = db.completionDao(),
        soundPlayer = mock(),
    )

    init {
        wheneverBlocking { alarmService.getAlarms(any()) }.thenReturn(emptyList<Alarm>())
        wheneverBlocking { alarmService.synchronizeAlarms(any(), any()) }.thenReturn(false)
    }

    private fun atNoon(): Long {
        val now = DateTimeUtils2.currentTimeMillis()
        return now.endOfDay() - 12 * 60 * 60 * 1000
    }

    private suspend fun create(
        title: String,
        parent: Long = 0,
        due: Long = 0,
        recurrence: String? = null,
        projectRules: String = "",
        completionDate: Long = 0,
    ): Task =
        Task(
            title = title,
            parent = parent,
            dueDate = due,
            recurrence = recurrence,
            projectRules = projectRules,
            completionDate = completionDate,
        ).also { taskDao.createNew(it) }

    private suspend fun fetch(task: Task) = taskDao.fetch(task.id)!!

    /**
     * Row 2: daily parent, daily child already self-repeated to tomorrow.
     * Ticking the parent must NOT re-complete the child (double-advance ->
     * the extra-day drift), and must still advance the parent by one day.
     */
    @Test
    fun parentTickLeavesSelfRepeatedRecurringChildAlone() = runBlocking {
        val noon = atNoon()
        DateTimeUtils2.setCurrentMillisFixed(noon)
        try {
            val tomorrow8 = noon.endOfDay() + 1 + 8 * 60 * 60 * 1000
            val parent = create("P", due = noon.endOfDay(), recurrence = "RRULE:FREQ=DAILY")
            val child = create("C", parent = parent.id, due = tomorrow8, recurrence = "RRULE:FREQ=DAILY")

            completer.setComplete(parent, true)

            val savedChild = fetch(child)
            assertEquals("child due untouched", tomorrow8, savedChild.dueDate)
            assertEquals("child stays open (its own next occurrence)", 0L, savedChild.completionDate)
            val savedParent = fetch(parent)
            assertEquals("parent advanced one day", 0L, savedParent.completionDate)
            assertTrue("parent due is tomorrow", savedParent.dueDate > noon.endOfDay())
        } finally {
            DateTimeUtils2.setCurrentMillisSystem()
        }
    }

    /**
     * Row 8: `children` (dependent) rule must not be blocked by a child that
     * has already done its work for today (self-repeated past today's end).
     */
    @Test
    fun dependentRuleIgnoresDoneForTodayChildren() = runBlocking {
        val noon = atNoon()
        DateTimeUtils2.setCurrentMillisFixed(noon)
        try {
            val tomorrow8 = noon.endOfDay() + 1 + 8 * 60 * 60 * 1000
            val parent =
                create("P", due = noon.endOfDay(), recurrence = "RRULE:FREQ=DAILY", projectRules = "children")
            create("done-today", parent = parent.id, due = tomorrow8, recurrence = "RRULE:FREQ=DAILY")

            val result = completer.setComplete(parent, true)

            assertTrue(
                "parent completes despite self-repeated child",
                result is CompletionResult.Applied,
            )
            assertTrue("parent advanced", fetch(parent).dueDate > noon.endOfDay())
        } finally {
            DateTimeUtils2.setCurrentMillisSystem()
        }
    }

    /**
     * Row 8 flip case: a genuinely open child (due today) still blocks the
     * dependent parent — the guard must not be gutted.
     */
    @Test
    fun dependentRuleStillBlocksOnOpenChildDueToday() = runBlocking {
        val noon = atNoon()
        DateTimeUtils2.setCurrentMillisFixed(noon)
        try {
            val parent =
                create("P", due = noon.endOfDay(), recurrence = "RRULE:FREQ=DAILY", projectRules = "children")
            val open = create("open", parent = parent.id, due = noon.endOfDay())

            val result = completer.setComplete(parent, true)

            assertTrue("refused while a child is due today", result is CompletionResult.BlockedBySubtasks)
            assertEquals(listOf(open.id), (result as CompletionResult.BlockedBySubtasks).openChildren)
        } finally {
            DateTimeUtils2.setCurrentMillisSystem()
        }
    }

    /**
     * Rows 1/4/16: plain children are permanent fixtures of a recurring
     * parent — they re-open with it AND their dates ride the occurrence delta
     * (staggered time-of-day preserved).
     */
    @Test
    fun plainChildrenReopenWithDatesRidingTheParentOccurrence() = runBlocking {
        val noon = atNoon()
        DateTimeUtils2.setCurrentMillisFixed(noon)
        try {
            val parent = create("P", due = noon.endOfDay(), recurrence = "RRULE:FREQ=DAILY")
            val child = create("C", parent = parent.id, due = noon.endOfDay())

            completer.setComplete(parent, true)

            val saved = fetch(child)
            val parentDelta = fetch(parent).dueDate - noon.endOfDay()
            assertEquals("child re-opened", 0L, saved.completionDate)
            assertEquals(
                "child due advanced by the parent's occurrence delta",
                noon.endOfDay() + parentDelta,
                saved.dueDate,
            )
            assertTrue("parent advanced into tomorrow", parentDelta > 0)
        } finally {
            DateTimeUtils2.setCurrentMillisSystem()
        }
    }

    /**
     * Rows 5/6 frequency mismatch: weekly child under a daily parent ticked
     * daily must keep its own schedule — the parent tick leaves it alone.
     */
    @Test
    fun parentTickDoesNotBurnWeeklyChildOccurrence() = runBlocking {
        val noon = atNoon()
        DateTimeUtils2.setCurrentMillisFixed(noon)
        try {
            val dueNextWeek = noon.endOfDay() + 6 * 86_400_000L
            val parent = create("P", due = noon.endOfDay(), recurrence = "RRULE:FREQ=DAILY")
            val child = create("C", parent = parent.id, due = dueNextWeek, recurrence = "RRULE:FREQ=WEEKLY")

            completer.setComplete(parent, true)

            val saved = fetch(child)
            assertEquals("weekly child due untouched", dueNextWeek, saved.dueDate)
            assertEquals("weekly child still open", 0L, saved.completionDate)
        } finally {
            DateTimeUtils2.setCurrentMillisSystem()
        }
    }

    /**
     * Repeat-from = completion date: the next occurrence must anchor to the
     * completion stamp, not the (possibly ancient) due date. Alex's report
     * 2026-12-04: after completion the task behaved as due-date based.
     */
    @Test
    fun repeatFromCompletionAnchorsNextOccurrenceToCompletionDate() = runBlocking {
        val noon = atNoon()
        DateTimeUtils2.setCurrentMillisFixed(noon)
        try {
            val ancientDue = noon.endOfDay() - 21 * 86_400_000L
            val parent = create("P", due = ancientDue, recurrence = "RRULE:FREQ=WEEKLY")
            val row = fetch(parent)
            row.repeatFrom = Task.RepeatFrom.COMPLETION_DATE
            taskDao.update(row)

            completer.setComplete(fetch(parent), true)

            val saved = fetch(parent)
            assertEquals("setting survives completion", Task.RepeatFrom.COMPLETION_DATE, saved.repeatFrom)
            assertEquals("rolled open", 0L, saved.completionDate)
            assertEquals(
                "rollover must not rewrite the recurrence rule (nothing to decrement here)",
                "RRULE:FREQ=WEEKLY",
                saved.recurrence,
            )
            assertTrue(
                "next due anchored to completion (+7d), not due-date (+7d from 3 weeks ago): due=${saved.dueDate}",
                saved.dueDate > noon.endOfDay(),
            )
        } finally {
            DateTimeUtils2.setCurrentMillisSystem()
        }
    }

    /**
     * Start-date advance under repeat-from-COMPLETION (the other repeatFrom
     * mode): no due date, start yesterday 08:00, completed now -> the next
     * occurrence anchors to the completion stamp, so the start must ride the
     * anchor->newDue span (not a now-anchored span). Daily rule: completion
     * today +1d => start moves yesterday->today 08:00, time-of-day preserved.
     */
    @Test
    fun repeatFromCompletionAdvancesStartDateByCompletionAnchor() = runBlocking {
        val noon = atNoon()
        DateTimeUtils2.setCurrentMillisFixed(noon)
        try {
            val startYesterday8am = noon.startOfDay() - 86_400_000L + 8 * 60 * 60 * 1000 + 1000
            val task = Task(
                title = "P",
                dueDate = 0,
                hideUntil = startYesterday8am,
                recurrence = "RRULE:FREQ=DAILY",
                repeatFrom = Task.RepeatFrom.COMPLETION_DATE,
            ).also { taskDao.createNew(it) }

            completer.setComplete(task, true)

            val saved = fetch(task)
            assertEquals("rolled open", 0L, saved.completionDate)
            assertTrue("due invented from completion anchor", saved.dueDate > 0)
            assertEquals(
                "start rides completion anchor: yesterday 08:00 -> today 08:00",
                noon.startOfDay() + 8 * 60 * 60 * 1000 + 1000,
                saved.hideUntil,
            )
        } finally {
            DateTimeUtils2.setCurrentMillisSystem()
        }
    }

    /**
     * Alex 2026-12-21: after completion the start date must move into the
     * future the same way the due date does. Start date == hideUntil with a
     * time component (hasStartTime). Daily recurrence, due today + start
     * today 08:00 -> after completion start must ride to tomorrow 08:00.
     */
    @Test
    fun repeatAdvancesStartDateAlongsideDueDate() = runBlocking {
        val noon = atNoon()
        DateTimeUtils2.setCurrentMillisFixed(noon)
        try {
            val start8am = noon.startOfDay() + 8 * 60 * 60 * 1000 + 1000 // seconds>0 => has start time
            val task = Task(
                title = "P",
                dueDate = noon.endOfDay(),
                hideUntil = start8am,
                recurrence = "RRULE:FREQ=DAILY",
            ).also { taskDao.createNew(it) }

            completer.setComplete(task, true)

            val saved = fetch(task)
            assertEquals("rolled open", 0L, saved.completionDate)
            assertTrue("due advanced", saved.dueDate > noon.endOfDay())
            assertTrue(
                "start date must advance with the due date: start=${saved.hideUntil} due=${saved.dueDate}",
                saved.hideUntil > start8am,
            )
        } finally {
            DateTimeUtils2.setCurrentMillisSystem()
        }
    }

    /**
     * The reported hole: recurring task with a start date but NO due date.
     * Completion invents a next-occurrence due date from now, but the start
     * date is left stranded in the past (setDueDateAdjustingHideUntil's guard
     * requires the OLD dueDate > 0). The start must move into the future too.
     */
    @Test
    fun repeatAdvancesStartDateWhenTaskHasNoDueDate() = runBlocking {
        val noon = atNoon()
        DateTimeUtils2.setCurrentMillisFixed(noon)
        try {
            val start8am = noon.startOfDay() + 8 * 60 * 60 * 1000 + 1000
            val task = Task(
                title = "P",
                dueDate = 0,
                hideUntil = start8am,
                recurrence = "RRULE:FREQ=DAILY",
            ).also { taskDao.createNew(it) }

            completer.setComplete(task, true)

            val saved = fetch(task)
            assertEquals("rolled open", 0L, saved.completionDate)
            assertTrue(
                "start date must move into the future even without a due date: start=${saved.hideUntil}",
                saved.hideUntil > start8am,
            )
        } finally {
            DateTimeUtils2.setCurrentMillisSystem()
        }
    }
}
