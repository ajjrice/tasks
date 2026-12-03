package org.tasks.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.tasks.time.DateTimeUtils2.currentTimeMillis

/** Menu label verb — localized at render time so history survives locale switches. */
enum class UndoVerb { COMPLETED, UNCOMPLETED, DELETED, RESTORED }

/**
 * What a history step reverts. Implementations carry everything an
 * [UndoStepExecutor] needs to walk the change back; the store itself never
 * interprets them.
 */
sealed interface UndoAction {
    /**
     * Reverting a completion (or un-completion) of one or more tasks: the row
     * plus whatever the cascade and recurrence touched. [tasks] is the exact
     * affected set captured by the completion pipeline.
     */
    data class Completion(val tasks: List<CompletionChange>) : UndoAction

    /**
     * Reverting a delete: moving [taskIds] (a subtree root set) back to
     * [originListUuid] under [originParent]. Only valid while the rows exist —
     * once the trash is emptied or purged, the executor fails and the step
     * greys out. Redo re-trashes into [trashListUuid].
     */
    data class Restore(
        val taskIds: List<Long>,
        val originListUuid: String,
        val originParent: Long,
        val trashListUuid: String,
    ) : UndoAction
}

/**
 * One task's tracked before/after state across a completion. Field-level so
 * undo can three-way-merge: a column is restored only when the row still
 * carries the [after] value (an intervening user edit wins). [oldDueDate] and
 * [oldStatus] additionally feed RepeatTaskHelper.undoRepeat for recurring
 * roots whose repeat fired (dueDate rolled forward as part of the completion).
 */
data class CompletionChange(
    val taskId: Long,
    val wasCompleted: Boolean,
    val oldCompletionDate: Long,
    val oldDueDate: Long,
    val oldStatus: Int,
    val afterCompletionDate: Long,
    val afterStatus: Int,
    val afterDueDate: Long,
    val afterHideUntil: Long,
)

/**
 * One entry in the undo history. [title] names the affected task and [verb]
 * supplies the localized action word at render time (history survives locale
 * switches); [invalid] marks steps whose rows are known gone
 * (rendered greyed, still popped through so the linear cursor stays honest).
 */
data class UndoStep(
    val id: Long,
    val title: String,
    val verb: UndoVerb,
    val timestamp: Long,
    val action: UndoAction,
    val invalid: Boolean = false,
)

/**
 * Linear undo/redo history with a cursor — the Ctrl+Z model:
 *
 * - [push] appends at the tip and discards the redo tail (a new action kills
 *   the redoable future, exactly like typing after Ctrl+Z).
 * - [peekUndo]/[commitUndo] walk the cursor back one step; redo walks forward.
 * - [popUndoThrough] backs the cursor to an older menu entry, handing back the
 *   whole stack to apply, newest-first: undoing an older entry also undoes the
 *   newer ones (they cannot be skipped).
 *
 * In-memory only: history dies with the process. Trash restores survive
 * restarts not through history but through the trash list itself being data.
 *
 * Threading: mutators are not internally synchronised; callers serialise them
 * (UI is main-confined; the executor applies under its own mutex).
 */
class UndoRedoStore(
    private val maxEntries: Int = DEFAULT_ENTRIES,
    val visibleCount: Int = VISIBLE_COUNT,
) {
    private val steps = mutableListOf<UndoStep>()
    private var cursor = 0
    private var nextId = 1L

    // Bumped on every mutation so UIs can collectAsState and re-read the
    // plain getters — the store stays Compose-free.
    private val _tick = MutableStateFlow(0)
    val tick: StateFlow<Int> = _tick.asStateFlow()

    val canUndo: Boolean get() = cursor > 0
    val canRedo: Boolean get() = cursor < steps.size
    val redoableCount: Int get() = steps.size - cursor

    /** Menu content: undoable steps, newest first, at most [visibleCount]. */
    fun undoableSteps(): List<UndoStep> =
        ((cursor - 1) downTo 0)
            .take(visibleCount)
            .map { steps[it] }

    fun peekUndo(): UndoStep? = steps.getOrNull(cursor - 1)

    fun commitUndo() {
        check(canUndo) { "nothing to undo" }
        cursor--
        _tick.value++
    }

    fun peekRedo(): UndoStep? = steps.getOrNull(cursor)

    fun commitRedo() {
        check(canRedo) { "nothing to redo" }
        cursor++
        _tick.value++
    }

    /**
     * Walk the cursor back through the step with [stepId] (inclusive) and
     * return everything that must be undone to get there, newest-first.
     * Returns empty when [stepId] is unknown or already-redoable.
     */
    fun popUndoThrough(stepId: Long): List<UndoStep> {
        val index = steps.indexOfFirst { it.id == stepId }
        if (index < 0 || index >= cursor) {
            return emptyList()
        }
        val popped = ArrayList(steps.subList(index, cursor)).apply { reverse() }
        cursor = index
        _tick.value++
        return popped
    }

    fun push(title: String, verb: UndoVerb, action: UndoAction): UndoStep {
        if (cursor < steps.size) {
            steps.subList(cursor, steps.size).clear()
        }
        val step = UndoStep(
            id = nextId++,
            title = title,
            verb = verb,
            timestamp = currentTimeMillis(),
            action = action,
        )
        steps.add(step)
        if (steps.size > maxEntries) {
            steps.removeAt(0)
        }
        cursor = steps.size
        _tick.value++
        return step
    }

    /** Mark a step whose rows are gone; it stays in the list, greyed. */
    fun markInvalid(stepId: Long) {
        val index = steps.indexOfFirst { it.id == stepId }
        if (index >= 0) {
            steps[index] = steps[index].copy(invalid = true)
            _tick.value++
        }
    }

    fun clear() {
        steps.clear()
        cursor = 0
        _tick.value++
    }

    companion object {
        const val DEFAULT_ENTRIES = 20
        const val VISIBLE_COUNT = 5
    }
}
