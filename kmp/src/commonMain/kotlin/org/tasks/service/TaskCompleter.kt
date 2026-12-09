package org.tasks.service

import co.touchlab.kermit.Logger
import com.todoroo.astrid.repeats.RepeatTaskHelper
import com.todoroo.astrid.repeats.RepeatTaskHelper.Companion.computePreviousDueDate
import org.tasks.audio.SoundPlayer
import org.tasks.broadcast.RefreshBroadcaster
import org.tasks.calendars.CalendarHelper
import org.tasks.data.ProjectRules
import org.tasks.data.TaskSaver
import org.tasks.data.hasRule
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.CompletionDao
import org.tasks.data.dao.TaskDao
import org.tasks.data.entity.Task
import org.tasks.data.setDueDateAdjustingHideUntil
import org.tasks.notifications.CancelReason
import org.tasks.notifications.Notifier
import org.tasks.time.DateTimeUtils2.currentTimeMillis
import org.tasks.time.endOfDay

private const val TAG = "TaskCompleter"

/**
 * Outcome of a completion attempt. A task carrying the `children` (dependent project)
 * rule cannot be completed while any direct subtask is incomplete (spec O11/O15); the
 * refusal names the open children so API/MCP callers can surface them.
 */
sealed interface CompletionResult {
    data object Applied : CompletionResult
    data class BlockedBySubtasks(val taskId: Long, val openChildren: List<Long>) : CompletionResult

    /**
     * The task is queued behind an incomplete earlier sibling in a `sequential`
     * project — the DIRECT guard only (v10/v11): subtasks of a gated project
     * are completable, and no surface treats them as blocked.
     */
    data class BlockedBySequence(val taskId: Long, val openSiblings: List<Long> = emptyList()) : CompletionResult
}

class TaskCompleter(
    private val taskDao: TaskDao,
    private val taskSaver: TaskSaver,
    private val notifier: Notifier,
    private val refreshBroadcaster: RefreshBroadcaster,
    private val repeatTaskHelper: RepeatTaskHelper,
    private val caldavDao: CaldavDao,
    private val calendarHelper: CalendarHelper,
    private val completionDao: CompletionDao,
    private val soundPlayer: SoundPlayer,
    private val refusals: CompletionRefusals = CompletionRefusals(),
    private val undoRedoStore: UndoRedoStore? = null,
) {
    /**
     * A recurring task whose next occurrence is already scheduled beyond today
     * has done its work for today: it either completed-and-repeated earlier,
     * or its next occurrence simply hasn't come round yet. Such tasks must not
     * be swept into a parent's completion cascade (double-advancing their
     * recurrence) and must not block the `children` (dependent-project) rule.
     *
     * Day-based due dates are end-of-day stamps in Tasks' urgency encoding, so
     * the cut is strictly after today's endOfDay — an open child due TODAY
     * (endOfDay) still counts as open.
     */
    private fun Task.isDoneForToday(now: Long): Boolean =
        isRecurring && dueDate > now.endOfDay()

    private suspend fun titlesOf(ids: List<Long>): List<String> =
        taskDao.fetch(ids).mapNotNull { it.title }.filter { it.isNotBlank() }

    suspend fun setComplete(taskId: Long, completed: Boolean = true): CompletionResult =
        taskDao
            .fetch(taskId)
            ?.let { setComplete(it, completed) }
            ?: run {
                Logger.e(tag = TAG) { "Could not find task $taskId" }
                CompletionResult.Applied
            }

    suspend fun setComplete(item: Task, completed: Boolean, includeChildren: Boolean = true): CompletionResult =
        setComplete(item, completed, includeChildren, currentTimeMillis())

    suspend fun setComplete(
        item: Task,
        completed: Boolean,
        includeChildren: Boolean,
        completedAt: Long,
        recordHistory: Boolean = true,
    ): CompletionResult {
        if (completed && item.projectRules.hasRule(ProjectRules.CHILDREN)) {
            val blockers = taskDao.getIncompleteChildrenIds(item.id)
                .mapNotNull { taskDao.fetch(it) }
                .filterNot { it.isDoneForToday(currentTimeMillis()) }
                .map { it.id }
            if (blockers.isNotEmpty()) {
                Logger.d(TAG) { "Completion of ${item.id} refused: open subtasks $blockers" }
                refusals.report(CompletionRefusals.Kind.SUBTASKS, titlesOf(blockers))
                return CompletionResult.BlockedBySubtasks(item.id, blockers)
            }
        }
        if (completed && taskDao.isSequenceBlocked(item.id)) {
            val blockers = taskDao.getSequenceBlockerIds(item.id)
            Logger.d(TAG) { "Completion of ${item.id} refused: queued behind incomplete siblings $blockers in a sequential project" }
            refusals.report(CompletionRefusals.Kind.SEQUENCE, titlesOf(blockers))
            return CompletionResult.BlockedBySequence(item.id, blockers)
        }
        val completionDate = if (completed) completedAt.takeIf { it > 0 } ?: currentTimeMillis() else 0L
        ArrayList<Task?>()
            .apply {
                if (includeChildren) {
                    // A recurring child that has already rolled past today is
                    // "done for today" — sweeping it in would complete it a
                    // second time and double-advance its recurrence (the
                    // extra-day drift on repeating checklists).
                    addAll(
                        taskDao
                            .getChildren(item.id)
                            .let { taskDao.fetch(it) }
                            .filterNot { completed && it.isDoneForToday(currentTimeMillis()) }
                    )
                }
                if (!completed) {
                    addAll(taskDao.getParents(item.id).let { taskDao.fetch(it) })
                }
                add(item)
            }
            .filterNotNull()
            .filter { it.isCompleted != completionDate > 0 }
            .filterNot { it.readOnly }
            .let { tasks ->
                val oldStatuses = tasks.associate { it.id to it.status }
                setComplete(tasks, completionDate, recordHistory)
                if (completed && !item.isRecurring) {
                    refreshBroadcaster.broadcastTaskCompleted(
                        ids = tasks.map { it.id },
                        oldStatuses = oldStatuses,
                    )
                }
            }
        return CompletionResult.Applied
    }

    /**
     * When a recurring parent advances to its next occurrence, plain (non-
     * recurring) descendants re-open with it — they are permanent fixtures of
     * the checklist. Their dates must ride along with the parent's occurrence,
     * or they accrete as overdue cruft with the original epoch's times
     * (time-of-day staggering included: a 08:00 child stays an 08:00 child).
     */
    private suspend fun shiftPlainDescendants(taskId: Long, oldDue: Long, newDue: Long) {
        val delta = newDue - oldDue
        if (oldDue <= 0 || newDue <= 0 || delta == 0L) {
            return
        }
        taskDao
            .getChildren(taskId)
            .let { taskDao.fetch(it) }
            .filter { !it.readOnly && !it.isRecurring }
            .forEach { child ->
                val original = child.copy()
                when {
                    child.dueDate > 0 -> child.setDueDateAdjustingHideUntil(
                        child.dueDate + delta,
                        shiftWithinDay = true,
                    )
                    child.hideUntil > 0 -> child.hideUntil += delta
                    else -> return@forEach
                }
                taskSaver.save(child, original)
            }
    }

    suspend fun setComplete(tasks: List<Task>, completionDate: Long, recordHistory: Boolean = true) {
        if (tasks.isEmpty()) {
            return
        }
        notifier.cancel(tasks.map { it.id }, CancelReason.COMPLETE)
        val oldStatuses = tasks.associate { it.id to it.status }
        val completed = completionDate > 0
        val repeated = ArrayList<Task>()
        Logger.d(TAG) { "Completing $tasks" }
        var savedRows: List<Task> = emptyList()
        completionDao.complete(
            tasks = tasks,
            completionDate = completionDate,
            afterSave = { updated ->
                savedRows = updated
                updated.forEach { saved ->
                    val original = tasks.find { it.id == saved.id }
                    taskSaver.afterSave(saved, original)
                }
                updated.forEach { task ->
                    if (completed && task.isRecurring) {
                        calendarHelper.updateEvent(task)

                        if (caldavDao.getAccountForTask(task.id)?.isSuppressRepeatingTasks != true) {
                            val preRepeatDueDate = task.dueDate
                            if (repeatTaskHelper.handleRepeat(task)) {
                                repeated.add(task)
                            }
                            if (task.completionDate == 0L) {
                                shiftPlainDescendants(task.id, preRepeatDueDate, task.dueDate)
                                // The reopened subtree/parents belong to the outer
                                // completion's history step — never a step of their own.
                                setComplete(task, false, true, currentTimeMillis(), recordHistory = false)
                            }
                        }
                    }
                }
            }
        )
        if (recordHistory) {
            recordCompletion(tasks, savedRows, completionDate)
        }
        repeated.lastOrNull()?.let { task ->
            val original = tasks.find { it.id == task.id }
            val oldDueDate = original?.dueDate?.takeIf { it > 0 }
                ?: computePreviousDueDate(task)
            refreshBroadcaster.broadcastTaskCompleted(
                ids = listOf(task.id),
                oldDueDate = oldDueDate,
                oldStatuses = oldStatuses.filterKeys { it == task.id },
            )
        }
        if (completed) {
            soundPlayer.playCompletionSound()
        }
        refreshBroadcaster.broadcastRefresh()
    }

    /**
     * One user action = one history step. Pre-images are the rows handed to
     * [completionDao]; post-images are the saved rows, which the repeat path
     * mutates in place (a fired repeat leaves completionDate rolled back to 0
     * and dueDate/hideUntil rolled forward — exactly what the executor needs
     * for undoRepeat).
     */
    private fun recordCompletion(tasks: List<Task>, saved: List<Task>, completionDate: Long) {
        val store = undoRedoStore ?: return
        val changes = saved.mapNotNull { after ->
            val before = tasks.find { it.id == after.id } ?: return@mapNotNull null
            CompletionChange(
                taskId = after.id,
                wasCompleted = before.completionDate > 0,
                oldCompletionDate = before.completionDate,
                oldDueDate = before.dueDate,
                oldStatus = before.status,
                afterCompletionDate = after.completionDate,
                afterStatus = after.status,
                afterDueDate = after.dueDate,
                afterHideUntil = after.hideUntil,
            )
        }
        if (changes.isEmpty()) {
            return
        }
        val title = tasks.first().title.orEmpty()
        store.push(
            title = if (tasks.size > 1) "$title (+${tasks.size - 1})" else title,
            verb = if (completionDate > 0) UndoVerb.COMPLETED else UndoVerb.UNCOMPLETED,
            action = UndoAction.Completion(changes),
        )
    }
}
