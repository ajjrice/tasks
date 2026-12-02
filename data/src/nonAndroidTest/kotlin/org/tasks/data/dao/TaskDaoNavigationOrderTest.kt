package org.tasks.data.dao

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.runBlocking
import org.tasks.data.db.Database
import org.tasks.data.entity.CaldavAccount
import org.tasks.data.entity.CaldavAccount.Companion.TYPE_CALDAV
import org.tasks.data.entity.CaldavCalendar
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Ordering queries backing the edit-pane Navigation section
 * (SPEC-edit-pane-navigation.md): children in the parent's subtask-list
 * order, and top-level tasks in the list's manual order.
 */
class TaskDaoNavigationOrderTest {
    private lateinit var db: Database
    private lateinit var taskDao: TaskDao
    private lateinit var caldavDao: CaldavDao
    private var calendars = 0

    @BeforeTest
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder<Database>()
            .setDriver(BundledSQLiteDriver())
            .addCallback(Database.CALLBACK)
            .build()
        taskDao = db.taskDao()
        caldavDao = db.caldavDao()
    }

    @AfterTest
    fun tearDown() {
        db.close()
    }

    @Test
    fun orderedChildrenFollowOrderColumn() = runBlocking {
        val parent = insertTask(order = null)
        val c = (1L..3L).associateWith { insertTask(parent = parent, order = it) }

        val ids = taskDao.getOrderedChildIds(parent)

        assertEquals(listOf(c[1L], c[2L], c[3L]), ids)
    }

    @Test
    fun orderedChildrenFallBackToCreationWithoutOrder() = runBlocking {
        val parent = insertTask()
        val first = insertTask(parent = parent, created = BASE + 1_000)
        val second = insertTask(parent = parent, created = BASE + 2_000)
        val ordered = insertTask(parent = parent, order = -5)

        // negative order sorts before the creation-time fallback values
        assertEquals(listOf(ordered, first, second), taskDao.getOrderedChildIds(parent))
    }

    @Test
    fun orderedChildrenExcludeCompletedAndDeletedAndNested() = runBlocking {
        val parent = insertTask()
        val keep = insertTask(parent = parent, order = 1)
        insertTask(parent = parent, order = 2, completed = true)
        insertTask(parent = parent, order = 3, deleted = true)
        insertTask(parent = keep) // grandchild: direct children only

        assertEquals(listOf(keep), taskDao.getOrderedChildIds(parent))
    }

    @Test
    fun topLevelOrderFollowsOrderColumnWithinCalendar() = runBlocking {
        val cal = setupCalendar()
        val a = insertTask(order = 1, calendar = cal)
        val b = insertTask(order = 2, calendar = cal)
        insertTask(parent = a, order = 3, calendar = cal) // not top-level
        insertTask(order = 4, calendar = cal, completed = true) // completed: skipped

        assertEquals(listOf(a, b), caldavDao.getTopLevelTaskIdsInOrder(cal))
    }

    @Test
    fun topLevelOrderIsScopedToOneCalendar() = runBlocking {
        val cal = setupCalendar()
        val other = setupCalendar()
        val inCal = insertTask(order = 1, calendar = cal)
        insertTask(order = 2, calendar = other)

        assertEquals(listOf(inCal), caldavDao.getTopLevelTaskIdsInOrder(cal))
    }

    @Test
    fun topLevelExcludesDeletedRows() = runBlocking {
        val cal = setupCalendar()
        val keep = insertTask(order = 1, calendar = cal)
        insertTask(order = 2, calendar = cal, deleted = true)

        assertEquals(listOf(keep), caldavDao.getTopLevelTaskIdsInOrder(cal))
    }

    private suspend fun insertTask(
        parent: Long = 0,
        order: Long? = null,
        created: Long = BASE,
        completed: Boolean = false,
        deleted: Boolean = false,
        calendar: String? = null,
    ): Long {
        val task = Task()
        task.creationDate = created
        taskDao.createNew(task)
        task.parent = parent
        task.order = order
        task.completionDate = if (completed) 12345L else 0L
        task.deletionDate = if (deleted) 12345L else 0L
        taskDao.update(task)
        calendar?.let { caldavDao.insert(CaldavTask(task = task.id, calendar = it)) }
        return task.id
    }

    private suspend fun setupCalendar(): String {
        val accountUuid = "account-nav"
        if (caldavDao.getAccountByUuid(accountUuid) == null) {
            caldavDao.insert(CaldavAccount(accountType = TYPE_CALDAV, uuid = accountUuid))
        }
        val calUuid = "calendar-nav-${++calendars}"
        caldavDao.insert(CaldavCalendar(account = accountUuid, uuid = calUuid))
        return calUuid
    }

    private companion object {
        const val BASE = 1_000_000_000_000L
    }
}
