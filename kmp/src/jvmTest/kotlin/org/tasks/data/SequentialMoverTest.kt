package org.tasks.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import org.tasks.DatabaseTest
import org.tasks.data.dao.APPLE_EPOCH
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavAccount.Companion.TYPE_CALDAV
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task
import org.tasks.filters.CaldavFilter
import org.tasks.preferences.AppPreferences
import org.tasks.service.TaskDeleter

class SequentialMoverTest : DatabaseTest() {
    private val taskDao = db.taskDao()
    private val caldavDao = db.caldavDao()

    private val taskDeleter = TaskDeleter(
        deletionDao = db.deletionDao(),
        taskDao = taskDao,
        caldavDao = caldavDao,
        refreshBroadcaster = mock(),
        vtodoCache = mock(),
        tasksPreferences = mock(),
        taskCleanup = object : org.tasks.service.TaskCleanup {},
    )

    private val appPreferences: AppPreferences = mock()

    private val taskMover = TaskMover(
        taskDao = taskDao,
        caldavDao = caldavDao,
        googleTaskDao = db.googleTaskDao(),
        dirtyDao = db.dirtyDao(),
        appPreferences = appPreferences,
        refreshBroadcaster = mock(),
        taskDeleter = taskDeleter,
    )

    private suspend fun fromList() = CaldavFilter(
        calendar = caldavDao.getCalendar(LIST)!!,
        account = caldavDao.getAccountByUuid(ACCOUNT)!!,
    )

    private suspend fun newTask(title: String, parent: Long = 0, projectRules: String = ""): Task {
        val task = Task(
            title = title,
            parent = parent,
            remoteId = "uuid-$title",
            projectRules = projectRules,
        )
        taskDao.createNew(task)
        caldavDao.insert(
            task = task,
            caldavTask = CaldavTask(task = task.id, calendar = LIST, remoteId = "uuid-$title"),
            addToTop = false,
        )
        return task
    }

    /** Mirrors CaldavDao.ORDER_BY_MANUAL: explicit order, else created fallback. */
    private fun effectiveOrder(task: Task): Long =
        task.order ?: ((task.creationDate - APPLE_EPOCH) / 1000)

    @Before
    fun setUp() = runBlocking {
        whenever(appPreferences.addTasksToTop()).thenReturn(false)
        caldavDao.insert(CaldavAccount(uuid = ACCOUNT, accountType = TYPE_CALDAV))
        caldavDao.insert(CaldavCalendar(uuid = LIST, account = ACCOUNT))
    }

    @Test
    fun reParentingIntoASequentialProjectLandsAtTheEnd() = runBlocking {
        val early = newTask("early") // created before the project's own children
        val project = newTask("project", projectRules = "sequential")
        val c1 = newTask("c1", parent = project.id)
        val c2 = newTask("c2", parent = project.id)

        taskMover.move(listOf(early.id), fromList(), project.id)

        val moved = taskDao.fetch(early.id)!!
        assertEquals(project.id, moved.parent)
        assertNotNull("sequential append must stamp an explicit order", moved.order)
        val lastBefore = maxOf(effectiveOrder(taskDao.fetch(c1.id)!!), effectiveOrder(taskDao.fetch(c2.id)!!))
        assertEquals(lastBefore + 1, moved.order)
    }

    @Test
    fun reParentingIntoAPlainProjectKeepsTheTasksOwnOrder() = runBlocking {
        val early = newTask("early")
        val project = newTask("project")
        newTask("c1", parent = project.id)

        taskMover.move(listOf(early.id), fromList(), project.id)

        val moved = taskDao.fetch(early.id)!!
        assertEquals(project.id, moved.parent)
        assertNull("no rule, no forced order", moved.order)
    }

    @Test
    fun movingTopLevelDoesNotTouchOrders() = runBlocking {
        val task = newTask("task")
        val project = newTask("project", projectRules = "sequential")
        val before = taskDao.fetch(task.id)!!.order

        taskMover.move(listOf(task.id), fromList(), 0L)

        assertEquals(before, taskDao.fetch(task.id)!!.order)
        assertEquals(0L, taskDao.fetch(task.id)!!.parent)
        assertNotNull(project.id)
    }

    companion object {
        private const val ACCOUNT = "account@test"
        private const val LIST = "list@test"
    }
}
