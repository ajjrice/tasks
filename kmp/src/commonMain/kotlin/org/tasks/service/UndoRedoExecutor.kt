package org.tasks.service

import com.todoroo.astrid.repeats.RepeatTaskHelper
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.tasks.data.TaskMover
import org.tasks.data.TaskSaver
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.TaskDao
import org.tasks.data.entity.Task
import org.tasks.filters.CaldavFilter
import org.tasks.time.DateTimeUtils2.currentTimeMillis

/**
 * Applies [UndoRedoStore] steps against the database.
 *
 * Undo/redo mirror the legacy snackbar-undo semantics: recurring rows go
 * through [RepeatTaskHelper.undoRepeat] (which rewinds the rolled-forward
 * occurrence), plain rows through [TaskCompleter.setComplete] with history
 * recording suppressed — undoing must not itself become undoable.
 *
 * Three-way merge: a row is only touched while it still carries the step's
 * recorded after-state (undo) / pre-state (redo); an intervening user edit
 * wins and that row is silently skipped. Rows that vanished entirely grey the
 * step out via [UndoRedoStore.markInvalid].
 *
 * Steps apply newest-first and the store cursor is moved before application
 * (invalid steps are still popped through — the linear cursor stays honest).
 * A mutex serialises applications so two rapid taps can't interleave.
 */
class UndoRedoExecutor(
    private val store: UndoRedoStore,
    private val taskDao: TaskDao,
    private val taskCompleter: TaskCompleter,
    private val repeatTaskHelper: RepeatTaskHelper,
    private val taskSaver: TaskSaver,
    private val taskMover: TaskMover,
    private val caldavDao: CaldavDao,
    private val trashService: TrashService,
) {
    private val mutex = Mutex()

    /** Undo the newest step. Returns the steps applied (empty when nothing to undo). */
    suspend fun undoNext(): List<UndoStep> = mutex.withLock {
        val step = store.peekUndo() ?: return@withLock emptyList()
        applyAll(store.popUndoThrough(step.id)) { applyUndo(it) }
    }

    /** Undo back to (and including) the menu entry [stepId]. */
    suspend fun undoThrough(stepId: Long): List<UndoStep> = mutex.withLock {
        applyAll(store.popUndoThrough(stepId)) { applyUndo(it) }
    }

    /** Redo exactly one step (D3: one step per tap). */
    suspend fun redoNext(): List<UndoStep> = mutex.withLock {
        val step = store.peekRedo() ?: return@withLock emptyList()
        store.commitRedo()
        applyAll(listOf(step)) { applyRedo(it) }
    }

    private suspend fun applyAll(
        steps: List<UndoStep>,
        apply: suspend (UndoStep) -> Unit,
    ): List<UndoStep> {
        steps.forEach { step ->
            if (!step.invalid) {
                apply(step)
            }
        }
        return steps
    }

    // region undo

    private suspend fun applyUndo(step: UndoStep) {
        when (val action = step.action) {
            is UndoAction.Completion -> undoCompletion(step, action)
            is UndoAction.Restore ->
                moveRestorable(step, action.taskIds, action.originListUuid, action.originParent, silenceAlarms = false)
        }
    }

    private suspend fun undoCompletion(step: UndoStep, action: UndoAction.Completion) {
        val byId = action.tasks.associateBy { it.taskId }
        val rows = taskDao.fetch(byId.keys.toList()).filterNot { it.readOnly }
        if (rows.size < byId.size) {
            store.markInvalid(step.id)
        }
        // Steps that UNCOMPLETED tasks (wasCompleted = the row was completed
        // before the step): undo restores the completion stamp directly —
        // routing through the completer would re-broadcast a completion and
        // could re-fire recurrence.
        val restoreCompleted = rows.filter { byId.getValue(it.id).wasCompleted }
        restoreCompleted.forEach { row ->
            val change = byId.getValue(row.id)
            if (row.completionDate == 0L) {
                val original = row.copy()
                row.completionDate = change.oldCompletionDate
                row.status = change.oldStatus
                taskSaver.save(row, original)
            }
        }
        // Steps that COMPLETED tasks: undo reopens. Recurring rows roll their
        // occurrence back via undoRepeat (precondition: the row is the
        // post-repeat state — true here because we re-fetched).
        val reopen = rows
            .filterNot { byId.getValue(it.id).wasCompleted }
            .filter { matchesAfter(it, byId.getValue(it.id)) }
        val (recurring, plain) = reopen.partition { it.isRecurring }
        recurring.forEach { row ->
            val change = byId.getValue(row.id)
            repeatTaskHelper.undoRepeat(row, change.oldDueDate, change.oldStatus)
        }
        if (plain.isNotEmpty()) {
            taskCompleter.setComplete(plain, 0L, recordHistory = false)
        }
    }

    /** Row still carries the step's recorded after-state? */
    private fun matchesAfter(row: Task, change: CompletionChange): Boolean =
        if (change.afterCompletionDate > 0) {
            row.completionDate == change.afterCompletionDate
        } else {
            // After-state is "not completed": either an uncomplete step (never
            // reaches here — handled by the wasCompleted branch) or a
            // completion whose repeat fired (rolled to 0, due rolled forward).
            row.completionDate == 0L &&
                (row.dueDate == change.afterDueDate || change.afterDueDate <= 0)
        }

    // endregion

    // region redo

    private suspend fun applyRedo(step: UndoStep) {
        when (val action = step.action) {
            is UndoAction.Completion -> redoCompletion(step, action)
            is UndoAction.Restore ->
                moveRestorable(step, action.taskIds, action.trashListUuid, 0L, silenceAlarms = true)
        }
    }

    private suspend fun redoCompletion(step: UndoStep, action: UndoAction.Completion) {
        val byId = action.tasks.associateBy { it.taskId }
        val rows = taskDao.fetch(byId.keys.toList()).filterNot { it.readOnly }
        if (rows.size < byId.size) {
            store.markInvalid(step.id)
        }
        val reComplete = rows
            .filter { !byId.getValue(it.id).wasCompleted }
            .filter { matchesRedoableCompletion(it, byId.getValue(it.id)) }
        if (reComplete.isNotEmpty()) {
            // Re-completing now: fresh stamp; recurrence re-fires through the
            // normal completion pipeline.
            taskCompleter.setComplete(reComplete, currentTimeMillis(), recordHistory = false)
        }
        // Redo of an UNCOMPLETE step: rows the undo just re-completed with the
        // original stamp need the uncomplete applied again; rows the user has
        // since touched (different stamp, or already uncomplete) are skipped.
        val reUncomplete = rows
            .filter { byId.getValue(it.id).wasCompleted }
            .filter { it.completionDate == byId.getValue(it.id).oldCompletionDate }
        if (reUncomplete.isNotEmpty()) {
            taskCompleter.setComplete(reUncomplete, 0L, recordHistory = false)
        }
    }

    /** Row still sits where the step left it, so re-applying makes sense? */
    private fun matchesRedoableCompletion(row: Task, change: CompletionChange): Boolean =
        row.completionDate == 0L &&
            (!row.isRecurring || row.dueDate == change.oldDueDate || change.oldDueDate <= 0)

    // endregion

    // region trash restores

    private suspend fun moveRestorable(
        step: UndoStep,
        taskIds: List<Long>,
        listUuid: String,
        parent: Long,
        silenceAlarms: Boolean,
    ) {
        if (taskDao.fetch(taskIds).isEmpty()) {
            store.markInvalid(step.id)
            return
        }
        val calendar = caldavDao.getCalendar(listUuid)
        val account = calendar?.account?.let { caldavDao.getAccountByUuid(it) }
        if (calendar == null || account == null) {
            store.markInvalid(step.id)
            return
        }
        taskMover.move(taskIds, CaldavFilter(calendar = calendar, account = account), parent)
        val subtree = taskIds + taskDao.getChildren(taskIds)
        trashService.silenceAlarms(subtree.distinct(), forward = silenceAlarms)
    }

    // endregion
}
