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
 * direct_incomplete_children / TaskContainer.isBlocked across both list-query
 * shapes: the non-recursive (astrid sort) and the recursive (manual/sorted) one.
 */
class BlockedChildrenQueryTest : DatabaseTest() {
    private val taskDao = db.taskDao()

    private val filter = TodayFilter(title = "Today")

    private suspend fun newTask(
        title: String,
        parent: Long = 0,
        completed: Boolean = false,
        deleted: Boolean = false,
        projectRules: String = "",
    ): Task {
        val task = Task(
            title = title,
            dueDate = currentTimeMillis(),
            parent = parent,
            completionDate = if (completed) currentTimeMillis() else 0,
            deletionDate = if (deleted) currentTimeMillis() else 0,
            projectRules = projectRules,
        )
        taskDao.createNew(task)
        return task
    }

    private suspend fun rows(astridSort: Boolean) = taskDao.fetchTasks(
        TaskListQuery.getQuery(
            DefaultQueryPreferences().apply {
                isAstridSort = astridSort
            },
            filter,
        )
    )

    private suspend fun assertBothPaths(
        expectedBlocked: Map<String, Boolean>,
        expectedCounts: Map<String, Int>,
    ) {
        for (astridSort in listOf(true, false)) {
            val rows = rows(astridSort).associateBy { it.title }
            expectedBlocked.forEach { (title, blocked) ->
                assertEquals("blocked for $title (astrid=$astridSort)", blocked, rows.getValue(title).isBlocked)
            }
            expectedCounts.forEach { (title, count) ->
                assertEquals(
                    "direct_incomplete_children for $title (astrid=$astridSort)",
                    count,
                    rows.getValue(title).directIncompleteChildren,
                )
            }
        }
    }

    @Test
    fun incompleteDirectChildrenBlockADependentParent() = runBlocking {
        val parent = newTask(PROJECT, projectRules = "children")
        newTask("c1", parent = parent.id)
        newTask("c2", parent = parent.id, completed = true)
        newTask("c3", parent = parent.id)

        assertBothPaths(
            expectedBlocked = mapOf(PROJECT to true),
            expectedCounts = mapOf(PROJECT to 2),
        )
    }

    @Test
    fun aFullyCompletedProjectIsNotBlocked() = runBlocking {
        val parent = newTask(PROJECT, projectRules = "children")
        newTask("c1", parent = parent.id, completed = true)

        assertBothPaths(
            expectedBlocked = mapOf(PROJECT to false),
            expectedCounts = mapOf(PROJECT to 0),
        )
    }

    @Test
    fun aProjectWithoutTheRuleIsNeverBlocked() = runBlocking {
        val parent = newTask(PROJECT)
        newTask("c1", parent = parent.id)

        assertBothPaths(
            expectedBlocked = mapOf(PROJECT to false),
            expectedCounts = mapOf(PROJECT to 0),
        )
    }

    @Test
    fun theSequentialRuleAloneDoesNotBlockCompletion() = runBlocking {
        val parent = newTask(PROJECT, projectRules = "sequential")
        newTask("c1", parent = parent.id)

        assertBothPaths(
            expectedBlocked = mapOf(PROJECT to false),
            expectedCounts = mapOf(PROJECT to 0),
        )
    }

    @Test
    fun grandchildrenNeverBlockTheProject() = runBlocking {
        val parent = newTask(PROJECT, projectRules = "children")
        val child = newTask("c1", parent = parent.id, completed = true)
        newTask("g1", parent = child.id)

        assertBothPaths(
            expectedBlocked = mapOf(PROJECT to false),
            expectedCounts = mapOf(PROJECT to 0),
        )
    }

    @Test
    fun deletedChildrenDoNotBlock() = runBlocking {
        val parent = newTask(PROJECT, projectRules = "children")
        newTask("c1", parent = parent.id, deleted = true)

        assertBothPaths(
            expectedBlocked = mapOf(PROJECT to false),
            expectedCounts = mapOf(PROJECT to 0),
        )
    }

    @Test
    fun unknownTokensAreIgnoredByTheGuard() = runBlocking {
        val parent = newTask(PROJECT, projectRules = "futurething;v2")
        newTask("c1", parent = parent.id)

        assertBothPaths(
            expectedBlocked = mapOf(PROJECT to false),
            expectedCounts = mapOf(PROJECT to 0),
        )
    }

    @Test
    fun anOrphanedRuleValueWithSubstringMatchStillUsesExactTokenSemantics() = runBlocking {
        // instr() guard is substring-based on purpose (cheap); the predicate
        // must still require the exact token.
        val parent = newTask(PROJECT, projectRules = "notchildren")
        newTask("c1", parent = parent.id)

        assertBothPaths(
            expectedBlocked = mapOf(PROJECT to false),
            expectedCounts = mapOf(PROJECT to 1),
        )
    }

    @Test
    fun aChildlessDependentProjectIsNotBlocked() = runBlocking {
        newTask(PROJECT, projectRules = "children")

        assertBothPaths(
            expectedBlocked = mapOf(PROJECT to false),
            expectedCounts = mapOf(PROJECT to 0),
        )
    }

    companion object {
        private const val PROJECT = "project"
    }
}
