package org.tasks.service

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.kotlin.mock
import org.tasks.DatabaseTest
import org.tasks.data.TaskSaver
import org.tasks.data.entity.Task

class UndoRedoExecutorTest : DatabaseTest() {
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
    private val store = UndoRedoStore()
    private val completer = TaskCompleter(
        taskDao = taskDao,
        taskSaver = taskSaver,
        notifier = mock(),
        refreshBroadcaster = mock(),
        repeatTaskHelper = mock(),
        caldavDao = db.caldavDao(),
        calendarHelper = mock(),
        completionDao = db.completionDao(),
        soundPlayer = mock(),
        undoRedoStore = store,
    )
    private val executor = UndoRedoExecutor(
        store = store,
        taskDao = taskDao,
        taskCompleter = completer,
        repeatTaskHelper = mock(),
        taskSaver = taskSaver,
        taskMover = mock(),
        caldavDao = db.caldavDao(),
        trashService = mock(),
    )

    private suspend fun newTask(title: String, parent: Long = 0, completedAt: Long = 0): Task {
        val task = Task(title = title, parent = parent, completionDate = completedAt)
        taskDao.createNew(task)
        return task
    }

    private suspend fun completionOf(task: Task): Long = taskDao.fetch(task.id)!!.completionDate

    @Test
    fun completingATaskRecordsOneStep() = runBlocking {
        val a = newTask("Buy milk")
        completer.setComplete(a, true)

        assertTrue(store.canUndo)
        val steps = store.undoableSteps()
        assertEquals(1, steps.size)
        assertEquals("Buy milk", steps.first().title)
        assertEquals(UndoVerb.COMPLETED, steps.first().verb)
        val change = (steps.first().action as UndoAction.Completion).tasks.single()
        assertFalse(change.wasCompleted)
        assertTrue(change.afterCompletionDate > 0)
    }

    @Test
    fun cascadeCompletingRecordsASingleStepCoveringAllRows() = runBlocking {
        val a = newTask("a")
        val b = newTask("b", parent = a.id)
        completer.setComplete(a, true)

        val step = store.undoableSteps().single()
        assertEquals(setOf(a.id, b.id), (step.action as UndoAction.Completion).tasks.map { it.taskId }.toSet())

        executor.undoNext()
        assertEquals(0L, completionOf(a))
        assertEquals(0L, completionOf(b))
    }

    @Test
    fun undoReopensThenRedoReCompletes() = runBlocking {
        val a = newTask("a")
        completer.setComplete(a, true)

        executor.undoNext()
        assertEquals(0L, completionOf(a))
        assertFalse(store.canUndo)
        assertTrue(store.canRedo)

        executor.redoNext()
        assertTrue(completionOf(a) > 0)
        assertTrue(store.canUndo)
    }

    @Test
    fun undoingAnUncompleteRestoresTheOriginalCompletionStamp() = runBlocking {
        val stamp = 1_600_000_000_000L
        val a = newTask("a", completedAt = stamp)
        completer.setComplete(a, false)

        assertEquals(0L, completionOf(a))
        assertEquals(UndoVerb.UNCOMPLETED, store.undoableSteps().single().verb)

        executor.undoNext()
        assertEquals(stamp, completionOf(a))
    }

    @Test
    fun redoOfAnUncompleteReappliesTheUncomplete() = runBlocking {
        val stamp = 1_600_000_000_000L
        val a = newTask("a", completedAt = stamp)
        completer.setComplete(a, false)

        executor.undoNext() // completed again (original stamp)
        executor.redoNext() // un-completed once more
        assertEquals(0L, completionOf(a))
    }

    @Test
    fun interveningUserEditWinsOverUndo() = runBlocking {
        val a = newTask("a")
        completer.setComplete(a, true)

        // User un-completes through the back channel (no history step): the
        // step's after-state no longer matches, so undo must skip the row.
        val row = taskDao.fetch(a.id)!!
        val original = row.copy()
        row.completionDate = 0L
        taskSaver.save(row, original)

        executor.undoNext()
        assertEquals(0L, completionOf(a))
    }

    @Test
    fun executorApplicationsAreNotRecordedAsNewSteps() = runBlocking {
        val a = newTask("a")
        completer.setComplete(a, true)
        executor.undoNext()
        // The undo's own un-complete must not have pushed a step: redo is
        // still exactly one step deep.
        assertEquals(1, store.redoableCount)
        executor.redoNext()
        assertEquals(1, store.undoableSteps().size)
    }
}
