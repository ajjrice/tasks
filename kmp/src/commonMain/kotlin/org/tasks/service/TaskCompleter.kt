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
import org.tasks.notifications.CancelReason
import org.tasks.notifications.Notifier
import org.tasks.time.DateTimeUtils2.currentTimeMillis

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
     * project (or hangs below a task that is) — the same closure that greys the
     * row out in the list.
     */
    /**
     * The task is queued behind an incomplete earlier sibling in a `sequential`
     * project — the DIRECT guard only (v10): subtasks of a gated project are
     * completable even while the project row itself greys out in the list.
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
) {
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
    ): CompletionResult {
        if (completed && item.projectRules.hasRule(ProjectRules.CHILDREN)) {
            val blockers = taskDao.getIncompleteChildrenIds(item.id)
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
                    addAll(taskDao.getChildren(item.id).let { taskDao.fetch(it) })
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
                setComplete(tasks, completionDate)
                if (completed && !item.isRecurring) {
                    refreshBroadcaster.broadcastTaskCompleted(
                        ids = tasks.map { it.id },
                        oldStatuses = oldStatuses,
                    )
                }
            }
        return CompletionResult.Applied
    }

    suspend fun setComplete(tasks: List<Task>, completionDate: Long) {
        if (tasks.isEmpty()) {
            return
        }
        notifier.cancel(tasks.map { it.id }, CancelReason.COMPLETE)
        val oldStatuses = tasks.associate { it.id to it.status }
        val completed = completionDate > 0
        val repeated = ArrayList<Task>()
        Logger.d(TAG) { "Completing $tasks" }
        completionDao.complete(
            tasks = tasks,
            completionDate = completionDate,
            afterSave = { updated ->
                updated.forEach { saved ->
                    val original = tasks.find { it.id == saved.id }
                    taskSaver.afterSave(saved, original)
                }
                updated.forEach { task ->
                    if (completed && task.isRecurring) {
                        calendarHelper.updateEvent(task)

                        if (caldavDao.getAccountForTask(task.id)?.isSuppressRepeatingTasks != true) {
                            if (repeatTaskHelper.handleRepeat(task)) {
                                repeated.add(task)
                            }
                            if (task.completionDate == 0L) {
                                setComplete(task, false)
                            }
                        }
                    }
                }
            }
        )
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
}
