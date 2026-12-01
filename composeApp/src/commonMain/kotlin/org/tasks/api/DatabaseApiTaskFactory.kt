package org.tasks.api

import org.tasks.data.TaskCreator
import org.tasks.data.TaskSaver
import org.tasks.data.dao.CaldavDao
import org.tasks.data.dao.GoogleTaskDao
import org.tasks.data.dao.TaskDao
import org.tasks.data.entity.CaldavTask
import org.tasks.data.entity.Task
import org.tasks.filters.CaldavFilter
import org.tasks.googleapis.DefaultListProvider

class DatabaseApiTaskFactory(
    private val taskDao: TaskDao,
    private val caldavDao: CaldavDao,
    private val googleTaskDao: GoogleTaskDao,
    private val taskCreator: TaskCreator,
    private val taskSaver: TaskSaver,
    private val defaultListProvider: DefaultListProvider,
) : ApiTaskFactory {

    override suspend fun defaultList(): CaldavFilter = defaultListProvider.getDefaultList()

    override suspend fun create(
        title: String,
        list: CaldavFilter,
        configure: (Task) -> Unit,
    ): Task {
        val task = taskCreator.createBlankTask(title = title).also(configure)
        // API/MCP inserts ALWAYS append to the BOTTOM of the "my order" range,
        // ignoring the addTasksToTop UI preference (Alex bug report 2026-11-29):
        // callers batch-create tasks in their intended order, and addToTop=true
        // assigns order = MIN(existing) - 1 per insert, so each new task floats
        // above the previous one and the batch lands REVERSED. This matches the
        // app's own rule for genuinely-new tasks (TaskEditViewModel uses
        // top = if (isNew) false else addTasksToTop()).
        taskDao.inTransaction {
            taskDao.createNew(task)
            if (list.isGoogleTasks) {
                googleTaskDao.insertAndShift(
                    task = task,
                    caldavTask = CaldavTask(task = task.id, calendar = list.uuid, remoteId = null),
                    top = false,
                )
            } else {
                caldavDao.insert(
                    task = task,
                    caldavTask = CaldavTask(task = task.id, calendar = list.uuid),
                    addToTop = false,
                )
            }
        }
        taskSaver.save(task, null)
        return task
    }
}
