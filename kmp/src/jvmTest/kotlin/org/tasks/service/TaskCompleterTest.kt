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

class TaskCompleterTest : DatabaseTest() {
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
    )

    private suspend fun newTask(title: String, parent: Long = 0, completedAt: Long = 0, projectRules: String = ""): Task {
        val task = Task(title = title, parent = parent, completionDate = completedAt, projectRules = projectRules)
        taskDao.createNew(task)
        return task
    }

    private suspend fun completionOf(task: Task): Long = taskDao.fetch(task.id)!!.completionDate

    @Test
    fun completingATaskCarriesDownIntoEverythingInsideIt() = runBlocking {
        val a = newTask("a")
        val b = newTask("b", parent = a.id)
        val c = newTask("c", parent = b.id)

        completer.setComplete(a, true)

        val stamp = completionOf(a)
        assertTrue(stamp > 0)
        assertEquals(stamp, completionOf(b))
        assertEquals(stamp, completionOf(c))
    }

    @Test
    fun completingLeavesWhatWasAlreadyFinishedWithItsOwnDate() = runBlocking {
        val a = newTask("a")
        val done = newTask("done", parent = a.id, completedAt = EARLIER)

        completer.setComplete(a, true)

        assertEquals(EARLIER, completionOf(done))
    }

    @Test
    fun unCompletingUndoesTheWholeSubtreeItsOwnCompletionFinished() = runBlocking {
        val a = newTask("a")
        val b = newTask("b", parent = a.id)
        val c = newTask("c", parent = b.id)
        completer.setComplete(a, true)

        completer.setComplete(taskDao.fetch(a.id)!!, false)

        assertFalse(taskDao.fetch(a.id)!!.isCompleted)
        assertFalse(taskDao.fetch(b.id)!!.isCompleted)
        assertFalse(taskDao.fetch(c.id)!!.isCompleted)
    }

    @Test
    fun unCompletingAParentResetsTheWholeChecklist() = runBlocking {
        val a = newTask("a")
        val cascaded = newTask("cascaded", parent = a.id)
        val ownAccount = newTask("ownAccount", parent = a.id, completedAt = EARLIER)
        completer.setComplete(a, true)

        completer.setComplete(taskDao.fetch(a.id)!!, false)

        assertFalse(taskDao.fetch(a.id)!!.isCompleted)
        assertFalse(taskDao.fetch(cascaded.id)!!.isCompleted)
        assertFalse(taskDao.fetch(ownAccount.id)!!.isCompleted)
    }

    @Test
    fun unCompletingReachesPastADescendantFinishedOnItsOwnAccount() = runBlocking {
        val a = newTask("a")
        val skipped = newTask("skipped", parent = a.id, completedAt = EARLIER)
        val underneath = newTask("underneath", parent = skipped.id)
        completer.setComplete(a, true)

        completer.setComplete(taskDao.fetch(a.id)!!, false)

        assertFalse(taskDao.fetch(skipped.id)!!.isCompleted)
        assertFalse(taskDao.fetch(underneath.id)!!.isCompleted)
    }

    @Test
    fun unCompletingSomethingInsideReopensEverythingAboveIt() = runBlocking {
        val a = newTask("a")
        val b = newTask("b", parent = a.id)
        val c = newTask("c", parent = b.id)
        completer.setComplete(a, true)

        completer.setComplete(taskDao.fetch(c.id)!!, false)

        assertFalse(taskDao.fetch(c.id)!!.isCompleted)
        assertFalse(taskDao.fetch(b.id)!!.isCompleted)
        assertFalse(taskDao.fetch(a.id)!!.isCompleted)
    }

    @Test
    fun unCompletingLeavesTasksOutsideTheSubtreeAlone() = runBlocking {
        val a = newTask("a")
        val b = newTask("b", parent = a.id)
        val elsewhere = newTask("elsewhere")
        completer.setComplete(a, true)
        completer.setComplete(elsewhere, true)
        val untouched = completionOf(elsewhere)

        completer.setComplete(taskDao.fetch(a.id)!!, false)

        assertFalse(taskDao.fetch(b.id)!!.isCompleted)
        assertEquals(untouched, completionOf(elsewhere))
    }

    @Test
    fun aDependentProjectRefusesCompletionWhileSubtasksAreOpen() = runBlocking {
        val project = newTask("project", projectRules = "children")
        val open = newTask("open", parent = project.id)
        newTask("done", parent = project.id, completedAt = EARLIER)

        val result = completer.setComplete(project, true)

        assertEquals(CompletionResult.BlockedBySubtasks(project.id, listOf(open.id)), result)
        assertEquals(0L, completionOf(project))
    }

    @Test
    fun aDependentProjectCompletesOnceEverySubtaskIsDone() = runBlocking {
        val project = newTask("project", projectRules = "children")
        newTask("c1", parent = project.id, completedAt = EARLIER)
        val open = newTask("c2", parent = project.id)

        completer.setComplete(open, true)
        val result = completer.setComplete(taskDao.fetch(project.id)!!, true)

        assertEquals(CompletionResult.Applied, result)
        assertTrue(completionOf(project) > 0)
    }

    @Test
    fun aProjectWithoutTheRuleCompletesOverOpenSubtasks() = runBlocking {
        val project = newTask("project", projectRules = "sequential")
        newTask("open", parent = project.id)

        val result = completer.setComplete(project, true)

        assertEquals(CompletionResult.Applied, result)
        assertTrue(completionOf(project) > 0)
    }

    @Test
    fun aLaterChildOfASequentialProjectRefusesOutOfTurnCompletion() = runBlocking {
        val project = newTask("project", projectRules = "sequential")
        val leader = newTask("leader", parent = project.id)
        val later = newTask("later", parent = project.id)

        val result = completer.setComplete(later, true)

        assertEquals(CompletionResult.BlockedBySequence(later.id, listOf(leader.id)), result)
        assertEquals(0L, completionOf(later))
    }

    @Test
    fun aDescendantOfAGatedProjectCompletesFreelyWhileTheProjectStaysGated() = runBlocking {
        // v10 guard/display split (SPEC-sequential-projects.md): `sequential`
        // orders a project's DIRECT children; a subtask is work inside a step,
        // not a later step, so it completes even while its gated parent row is
        // greyed out and its own completion is refused.
        val project = newTask("project", projectRules = "sequential")
        val leader = newTask("leader", parent = project.id)
        val gated = newTask("gated", parent = project.id)
        val sub = newTask("sub", parent = gated.id)

        assertEquals(CompletionResult.Applied, completer.setComplete(sub, true, includeChildren = false))
        assertTrue(completionOf(sub) > 0)

        // The gated direct child is still queued behind the leader.
        assertEquals(
            CompletionResult.BlockedBySequence(gated.id, listOf(leader.id)),
            completer.setComplete(gated, true, includeChildren = false),
        )
    }

    @Test
    fun theLeaderOfASequentialProjectCompletesFreely() = runBlocking {
        val project = newTask("project", projectRules = "sequential")
        val leader = newTask("leader", parent = project.id)
        newTask("later", parent = project.id)

        assertEquals(CompletionResult.Applied, completer.setComplete(leader, true))
        assertTrue(completionOf(leader) > 0)
    }

    @Test
    fun unCompletingADependentProjectIsAlwaysAllowed() = runBlocking {
        val project = newTask("project", projectRules = "children", completedAt = EARLIER)
        newTask("open", parent = project.id)

        val result = completer.setComplete(taskDao.fetch(project.id)!!, false)

        assertEquals(CompletionResult.Applied, result)
        assertEquals(0L, completionOf(project))
    }

    @Test
    fun grandchildrenDoNotBlockTheDependentProject() = runBlocking {
        val project = newTask("project", projectRules = "children")
        val child = newTask("child", parent = project.id, completedAt = EARLIER)
        newTask("grandchild", parent = child.id)

        val result = completer.setComplete(taskDao.fetch(project.id)!!, true)

        assertEquals(CompletionResult.Applied, result)
    }

    companion object {
        private const val EARLIER = 1_700_000_000_000L
    }
}
