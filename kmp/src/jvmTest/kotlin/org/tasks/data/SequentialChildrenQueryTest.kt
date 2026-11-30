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
 * childBlocked half of the spec: inside a `sequential` parent only the first
 * incomplete child (my-order) is live; later open siblings report
 * TaskContainer.isBlocked.
 */
class SequentialChildrenQueryTest : DatabaseTest() {
    private val taskDao = db.taskDao()

    private val filter = TodayFilter(title = "Today")

    private suspend fun newTask(
        title: String,
        parent: Long = 0,
        order: Long? = null,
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
        task.order = order
        taskDao.createNew(task)
        return task
    }

    private suspend fun blockedByTitle(astridSort: Boolean): Map<String, Boolean> =
        taskDao.fetchTasks(
            TaskListQuery.getQuery(
                DefaultQueryPreferences().apply { isAstridSort = astridSort },
                filter,
            )
        ).associate { it.title!! to it.isBlocked }

    private suspend fun assertBothPaths(expected: Map<String, Boolean>) {
        for (astridSort in listOf(true, false)) {
            assertEquals("astridSort=$astridSort", expected, blockedByTitle(astridSort))
        }
    }

    @Test
    fun onlyTheFirstOpenChildOfASequentialProjectIsLive() = runBlocking {
        val project = newTask("project", projectRules = "sequential")
        newTask("c1", parent = project.id, order = 1)
        newTask("c2", parent = project.id, order = 2)
        newTask("c3", parent = project.id, order = 3)

        assertBothPaths(
            mapOf(
                "project" to false,
                "c1" to false,
                "c2" to true,
                "c3" to true,
            )
        )
    }

    @Test
    fun completingTheLeaderUnblocksTheNext() = runBlocking {
        val project = newTask("project", projectRules = "sequential")
        newTask("c1", parent = project.id, order = 1, completed = true)
        newTask("c2", parent = project.id, order = 2)
        newTask("c3", parent = project.id, order = 3)

        assertBothPaths(
            mapOf(
                "project" to false,
                "c1" to false,
                "c2" to false,
                "c3" to true,
            )
        )
    }

    @Test
    fun aSequentialParentGatesNothingOnceItsChildrenAreOpenButPlain() = runBlocking {
        val project = newTask("project")
        newTask("c1", parent = project.id, order = 1)
        newTask("c2", parent = project.id, order = 2)

        assertBothPaths(mapOf("project" to false, "c1" to false, "c2" to false))
    }

    @Test
    fun creationOrderBreaksTiesWhenNoExplicitOrderIsSet() = runBlocking {
        val project = newTask("project", projectRules = "sequential")
        newTask("c1", parent = project.id)
        newTask("c2", parent = project.id)

        // both orders NULL -> created fallback (id tie-break on equal seconds):
        // the earlier-created child leads, the later one waits.
        assertBothPaths(mapOf("project" to false, "c1" to false, "c2" to true))
    }

    @Test
    fun aDeletedEarlierSiblingDoesNotBlock() = runBlocking {
        val project = newTask("project", projectRules = "sequential")
        newTask("c1", parent = project.id, order = 1, deleted = true)
        newTask("c2", parent = project.id, order = 2)

        assertBothPaths(mapOf("project" to false, "c2" to false))
    }

    @Test
    fun aCompletedLaterSiblingIsNeverBlocked() = runBlocking {
        val project = newTask("project", projectRules = "sequential")
        newTask("c1", parent = project.id, order = 1)
        newTask("c2", parent = project.id, order = 2, completed = true)

        assertBothPaths(mapOf("project" to false, "c1" to false, "c2" to false))
    }

    @Test
    fun topTasksAreNeverBlockedBySequence() = runBlocking {
        newTask("solo", order = 5)

        assertBothPaths(mapOf("solo" to false))
    }
}
