package org.tasks.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tasks.DatabaseTest
import org.tasks.data.entity.Task
import org.tasks.filters.TodayFilter
import org.tasks.preferences.DefaultQueryPreferences
import org.tasks.time.DateTimeUtils2.currentTimeMillis

/**
 * "Show blocked" sort setting: with showBlocked = false the list query omits
 * blocked rows entirely (both query paths); with the default true they remain,
 * projected as blocked for the grey-out. Sequence blocks propagate down the tree
 * (v9), so with hiding on, a blocked row leaves with its (equally blocked) subtree;
 * the project's live leader and its subtree stay visible.
 */
class BlockedVisibilityQueryTest : DatabaseTest() {
    private val taskDao = db.taskDao()

    private val filter = TodayFilter(title = "Today")

    private suspend fun newTask(
        title: String,
        parent: Long = 0,
        order: Long? = null,
        completed: Boolean = false,
        projectRules: String = "",
    ): Task {
        val task = Task(
            title = title,
            dueDate = currentTimeMillis(),
            parent = parent,
            completionDate = if (completed) currentTimeMillis() else 0,
            projectRules = projectRules,
        )
        task.order = order
        taskDao.createNew(task)
        return task
    }

    private suspend fun titles(showBlocked: Boolean, astridSort: Boolean): List<String> =
        taskDao.fetchTasks(
            TaskListQuery.getQuery(
                DefaultQueryPreferences().apply {
                    isAstridSort = astridSort
                    this.showBlocked = showBlocked
                },
                filter,
            )
        ).map { it.title!! }.sorted()

    private suspend fun assertBothPaths(showBlocked: Boolean, expected: List<String>) {
        for (astridSort in listOf(true, false)) {
            assertEquals(
                "astridSort=$astridSort showBlocked=$showBlocked",
                expected.sorted(),
                titles(showBlocked, astridSort),
            )
        }
    }

    @Test
    fun defaultShowsBlockedRowsFlagged() = runBlocking {
        val project = newTask("project", projectRules = "sequential;children")
        newTask("c1", parent = project.id, order = 1)
        newTask("c2", parent = project.id, order = 2)
        val blocked = taskDao.fetchTasks(
            TaskListQuery.getQuery(DefaultQueryPreferences(), filter)
        ).associate { it.title!! to it.isBlocked }
        assertTrue(blocked.getValue("c2"))
        assertFalse(blocked.getValue("c1"))
    }

    @Test
    fun hidingRemovesSequenceBlockedSiblingsButKeepsTheLeader() = runBlocking {
        val project = newTask("project", projectRules = "sequential")
        newTask("c1", parent = project.id, order = 1)
        newTask("c2", parent = project.id, order = 2)
        assertBothPaths(showBlocked = true, expected = listOf("project", "c1", "c2"))
        assertBothPaths(showBlocked = false, expected = listOf("project", "c1"))
    }

    @Test
    fun hidingRemovesDependentParentWithIncompleteChildren() = runBlocking {
        val project = newTask("project", projectRules = "children")
        newTask("c1", parent = project.id, order = 1)
        assertBothPaths(showBlocked = true, expected = listOf("project", "c1"))
        assertBothPaths(showBlocked = false, expected = listOf("c1"))
    }

    @Test
    fun hidingRemovesTheWholeBlockedSubtree() = runBlocking {
        // v9: sequence blocks propagate DOWN the tree, so the descendant of a blocked
        // row is itself blocked — with "show blocked" off the entire subtree disappears.
        val project = newTask("project", projectRules = "sequential")
        newTask("c1", parent = project.id, order = 1)          // leader: incomplete, unblocked
        val blocked = newTask("c2", parent = project.id, order = 2)
        newTask("sub", parent = blocked.id, order = 1)
        assertBothPaths(showBlocked = false, expected = listOf("project", "c1"))
        assertBothPaths(showBlocked = true, expected = listOf("project", "c1", "c2", "sub"))
    }

    @Test
    fun completedDependentParentIsNotHidden() = runBlocking {
        val project = newTask("project", projectRules = "children", completed = true)
        newTask("c1", parent = project.id, order = 1)
        // Completed tasks are filtered out by TodayFilter's own predicate; the blocked
        // condition must not hide the (live) child and must not error on the row.
        val visible = titles(showBlocked = false, astridSort = false)
        assertTrue(visible.contains("c1"))
    }
}
