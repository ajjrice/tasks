package org.tasks.api

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.mockito.kotlin.mock
import org.tasks.DatabaseTest
import org.tasks.data.TaskCreator
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavAccount.Companion.TYPE_CALDAV
import org.tasks.data.entity.CaldavAccount.Companion.TYPE_GOOGLE_TASKS
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task
import org.tasks.filters.CaldavFilter

class DatabaseApiTaskFactoryTest : DatabaseTest() {
    private val taskDao = db.taskDao()
    private val caldavDao = db.caldavDao()
    private val googleTaskDao = db.googleTaskDao()

    private val factory = DatabaseApiTaskFactory(
        taskDao = taskDao,
        caldavDao = caldavDao,
        googleTaskDao = googleTaskDao,
        taskCreator = TaskCreator(),
        taskSaver = mock(),
        defaultListProvider = mock(),
    )

    @Test
    fun googleTasksAreCreatedWithoutARemoteId() = runBlocking {
        val list = list(TYPE_GOOGLE_TASKS)

        val task = factory.create("new", list) {}

        assertNull(caldavDao.getTask(task.id)!!.remoteId)
    }

    // API/MCP inserts ALWAYS append to the bottom of the "my order" range, even
    // where the UI's addTasksToTop preference would place a task at the top:
    // agents batch-create in intended order, and top-insertion reverses batches
    // (Alex bug report 2026-11-29).
    @Test
    fun googleTasksAlwaysGoAfterTheRest() = runBlocking {
        val list = list(TYPE_GOOGLE_TASKS)
        val existing = existingTask(list, order = 0)

        val task = factory.create("new", list) {}

        assertEquals(1L, taskDao.fetch(task.id)!!.order)
        assertEquals(0L, taskDao.fetch(existing)!!.order)
    }

    @Test
    fun caldavBatchCreationKeepsIntendedOrder() = runBlocking {
        val list = list(TYPE_CALDAV)
        // A high existing order anchors the append range above the creation-time
        // fallback (CaldavDao only assigns max+1 while max >= the task's creation
        // epoch; otherwise order stays NULL and the row sorts by its created
        // stamp — still bottom-ascending, but not comparable here).
        existingTask(list, order = 10_000_000_000L)

        val ids = (1..3).map { factory.create("step $it", list) {}.id }

        val orders = ids.map { taskDao.fetch(it)!!.order }
        assertEquals(
            listOf(10_000_000_001L, 10_000_000_002L, 10_000_000_003L),
            orders,
        )
    }

    @Test
    fun caldavTasksStillGetARemoteId() = runBlocking {
        val list = list(TYPE_CALDAV)

        val task = factory.create("new", list) {}

        assertNotNull(caldavDao.getTask(task.id)!!.remoteId)
    }

    private suspend fun list(type: Int): CaldavFilter {
        val account = CaldavAccount(uuid = "account-$type", accountType = type)
        caldavDao.insert(account)
        val calendar = CaldavCalendar(account = account.uuid, uuid = "calendar-$type")
        caldavDao.insert(calendar)
        return CaldavFilter(calendar = calendar, account = account)
    }

    private suspend fun existingTask(list: CaldavFilter, order: Long): Long {
        val id = taskDao.createNew(Task(title = "existing", order = order))
        caldavDao.insert(CaldavTask(task = id, calendar = list.uuid, remoteId = "remote-existing"))
        return id
    }
}
