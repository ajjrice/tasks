package org.tasks.compose.tasklist

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.tasks.DatabaseTest
import org.tasks.data.TaskContainer
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavAccount.Companion.TYPE_CALDAV
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task
import org.tasks.tasklist.SectionedDataSource

/**
 * Sequential-project clamping in [CaldavTaskReorderer]: reorder moves inside a
 * `sequential` parent are refused; the same move in a plain parent commits.
 */
class SequentialReorderTest : DatabaseTest() {
    private val taskDao = db.taskDao()
    private val caldavDao = db.caldavDao()

    private val reorderer = CaldavTaskReorderer(caldavDao, taskDao)

    @Before
    fun setUp() = runBlocking {
        caldavDao.insert(CaldavAccount(uuid = ACCOUNT, accountType = TYPE_CALDAV))
        caldavDao.insert(CaldavCalendar(uuid = LIST, account = ACCOUNT))
    }

    private suspend fun task(
        title: String,
        parent: Long = 0,
        order: Long,
        projectRules: String = "",
    ): Task {
        val task = Task(title = title, parent = parent, remoteId = "uuid-$title", projectRules = projectRules)
        task.order = order
        taskDao.createNew(task)
        caldavDao.insert(
            task = task,
            caldavTask = CaldavTask(task = task.id, calendar = LIST, remoteId = "uuid-$title"),
            addToTop = false,
        )
        return task
    }

    private suspend fun row(task: Task, order: Long) = TaskContainer(
        task = taskDao.fetch(task.id)!!,
        caldavTask = caldavDao.getTask(task.id),
        indent = if (task.parent == 0L) 0 else 1,
        primarySort = if (task.parent == 0L) order else 0,
        secondarySort = if (task.parent == 0L) 0 else order,
    )

    @Test
    fun reorderInsideASequentialProjectIsRefused() = runBlocking {
        val project = task("project", order = 1, projectRules = "sequential")
        val c1 = task("c1", parent = project.id, order = 1)
        val c2 = task("c2", parent = project.id, order = 2)
        val dataSource = SectionedDataSource(
            tasks = listOf(row(c1, 1), row(c2, 2)),
            disableHeaders = true,
        )

        val moved = reorderer.move(dataSource, emptyMap(), taskId = c2.id, up = true)

        assertFalse("sequential parents lock their child order", moved)
        assertEquals(2L, taskDao.fetch(c2.id)!!.order)
    }

    @Test
    fun reorderInsideAPlainProjectCommits() = runBlocking {
        val project = task("project", order = 1)
        val c1 = task("c1", parent = project.id, order = 1)
        val c2 = task("c2", parent = project.id, order = 2)
        val dataSource = SectionedDataSource(
            tasks = listOf(row(c1, 1), row(c2, 2)),
            disableHeaders = true,
        )

        val moved = reorderer.move(dataSource, emptyMap(), taskId = c2.id, up = true)

        assertTrue(moved)
        assertTrue("c2 took c1's slot", taskDao.fetch(c2.id)!!.order!! < 2)
    }

    @Test
    fun dropMoveInsideASequentialProjectIsRefused() = runBlocking {
        val project = task("project", order = 1, projectRules = "sequential")
        val c1 = task("c1", parent = project.id, order = 1)
        val c2 = task("c2", parent = project.id, order = 2)
        val dataSource = SectionedDataSource(
            tasks = listOf(row(c2, 2), row(c1, 1)),
            disableHeaders = true,
        )

        val moved = reorderer.dropMove(dataSource, emptyMap(), taskId = c2.id, dropIndex = 1)

        assertFalse(moved)
        assertEquals(2L, taskDao.fetch(c2.id)!!.order)
    }

    companion object {
        private const val ACCOUNT = "account@test"
        private const val LIST = "list@test"
    }
}
