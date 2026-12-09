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
 * blocked rows (both query paths); with the default true they remain,
 * projected as blocked for the grey-out. v11 (SPEC-sequential-projects.md):
 * no downward inheritance — descendants of a gated row are ordinary — and a
 * blocked row with live subtasks is EXEMPT from hiding: it stays visible and
 * dimmed so its subtree stays reachable.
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
    fun hidingRemovesDependentParentOnlyWhenItHasNoLiveChildren() = runBlocking {
        // v11: the children-rule block IS "has incomplete children", so such a
        // project is exactly the exempt case - visible and dimmed, with its
        // children as ordinary rows.
        val project = newTask("project", projectRules = "children")
        newTask("c1", parent = project.id, order = 1)
        assertBothPaths(showBlocked = true, expected = listOf("project", "c1"))
        assertBothPaths(showBlocked = false, expected = listOf("project", "c1"))
    }

    @Test
    fun blockedParentWithActiveSubtaskStaysVisibleAndDimmed() = runBlocking {
        // Alex's Weekly Review case: a sequence-gated project with live
        // subtasks must survive show-blocked=off - parent visible+dimmed,
        // children rendered as normal rows.
        val seq = newTask("seq", projectRules = "sequential")
        newTask("leader", parent = seq.id, order = 1)
        val gated = newTask("gated", parent = seq.id, order = 2)
        newTask("work", parent = gated.id, order = 1)
        assertBothPaths(showBlocked = false, expected = listOf("seq", "leader", "gated", "work"))
        val rows = taskDao.fetchTasks(
            TaskListQuery.getQuery(
                DefaultQueryPreferences().apply { showBlocked = false },
                filter,
            )
        ).associate { it.title!! to it.isBlocked }
        assertTrue("gated parent stays dimmed", rows.getValue("gated"))
        assertFalse("children render as normal", rows.getValue("work"))
        assertFalse("subtasks of the leader are ordinary", rows.getValue("leader"))
    }

    @Test
    fun blockedLeafWithoutChildrenIsStillHidden() = runBlocking {
        // The exemption rescues parents with live work below them, not dead
        // ends: a blocked leaf whose only child is completed stays hidden.
        // (The completed child itself is an ordinary row and shows —
        // showCompleted defaults to true in these tests.)
        val project = newTask("project", projectRules = "sequential")
        newTask("c1", parent = project.id, order = 1)
        val gated = newTask("c2", parent = project.id, order = 2)
        newTask("done", parent = gated.id, order = 1, completed = true)
        assertBothPaths(showBlocked = false, expected = listOf("project", "c1", "done"))
    }

    @Test
    fun blockedSubtreeStaysWholeAndVisible() = runBlocking {
        // v11: the gated row keeps its flag, its descendants are ordinary -
        // with hiding on, the exempt parent and its now-unblocked subtree all
        // stay visible (the v9 closure that dropped the whole subtree is gone).
        val project = newTask("project", projectRules = "sequential")
        newTask("c1", parent = project.id, order = 1)          // leader: incomplete, unblocked
        val blocked = newTask("c2", parent = project.id, order = 2)
        newTask("sub", parent = blocked.id, order = 1)
        assertBothPaths(showBlocked = false, expected = listOf("project", "c1", "c2", "sub"))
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
