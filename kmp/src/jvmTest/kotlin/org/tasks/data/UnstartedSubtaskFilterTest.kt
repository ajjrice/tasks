package org.tasks.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.tasks.DatabaseTest
import org.tasks.data.entity.Task
import org.tasks.filters.TodayFilter
import org.tasks.preferences.DefaultQueryPreferences
import org.tasks.time.DateTimeUtils2.currentTimeMillis

/**
 * "Show unstarted" OFF must keep future-start subtasks out of the list even
 * when their parent is started and matched by the filter. The parent's match
 * must not smuggle unstarted children in through the recursive expansion.
 */
class UnstartedSubtaskFilterTest : DatabaseTest() {
    private val taskDao = db.taskDao()

    private val filter = TodayFilter(title = "Today")

    private suspend fun newTask(
        title: String,
        parent: Long = 0,
        hideUntil: Long = 0,
    ): Task {
        val task = Task(
            title = title,
            dueDate = currentTimeMillis(),
            parent = parent,
            hideUntil = hideUntil,
        )
        taskDao.createNew(task)
        return task
    }

    private suspend fun titles(astridSort: Boolean, showHidden: Boolean): List<String> =
        taskDao.fetchTasks(
            TaskListQuery.getQuery(
                DefaultQueryPreferences().apply {
                    isAstridSort = astridSort
                    this.showHidden = showHidden
                },
                filter,
            )
        ).map { it.title!! }

    @Test
    fun unstartedSubtasksOfAStartedProjectStayHiddenWhileShowUnstartedIsOff() = runBlocking {
        val tomorrow = currentTimeMillis() + 86_400_000L
        val project = newTask("project")
        newTask("started-child", parent = project.id)
        newTask("future-child", parent = project.id, hideUntil = tomorrow)

        for (astridSort in listOf(true, false)) {
            val titles = titles(astridSort, showHidden = false)
            assertEquals("astridSort=$astridSort", listOf("project", "started-child"), titles.sorted())
        }
    }

    @Test
    fun unstartedSubtasksAppearWhenShowUnstartedIsOn() = runBlocking {
        val tomorrow = currentTimeMillis() + 86_400_000L
        val project = newTask("project")
        newTask("future-child", parent = project.id, hideUntil = tomorrow)

        for (astridSort in listOf(true, false)) {
            val titles = titles(astridSort, showHidden = true)
            assertEquals("astridSort=$astridSort", listOf("future-child", "project"), titles.sorted())
        }
    }
}
