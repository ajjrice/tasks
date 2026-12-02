package org.tasks.widget

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import co.touchlab.kermit.Logger
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.tasks.MainActivity
import org.tasks.data.TaskSaver
import org.tasks.data.dao.TaskDao
import org.tasks.notifications.AndroidNotifier
import org.tasks.preferences.TasksPreferences
import org.tasks.service.TaskCompleter

/**
 * Trampoline for every click that lands on the widget list itself: the
 * RemoteViews adapter rows carry fill-in intents fired against the provider's
 * PendingIntent template. Kept invisible (translucent + excluded from recents)
 * so it only ever bounces work or starts MainActivity. Ported from the legacy
 * Hilt trampoline; date-time rescheduling is not ported (due-tap opens the
 * editor instead), and analytics is dropped.
 */
class WidgetClickActivity : ComponentActivity() {
    private val taskCompleter: TaskCompleter by inject()
    private val taskSaver: TaskSaver by inject()
    private val taskDao: TaskDao by inject()
    private val tasksPreferences: TasksPreferences by inject()

    private val widgetId: Int
        get() = intent.getIntExtra(EXTRA_WIDGET, -1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val action = intent.action
        if (action.isNullOrEmpty()) {
            finish()
            return
        }
        when (action) {
            COMPLETE_TASK -> {
                val taskId = intent.getLongExtra(EXTRA_TASK_ID, 0L)
                val completed = intent.getBooleanExtra(EXTRA_COMPLETED, false)
                Logger.d(tag = TAG) { "$action taskId=$taskId completed=$completed" }
                if (taskId > 0) {
                    lifecycleScope.launch(NonCancellable) {
                        val widgetPreferences = WidgetPreferences(tasksPreferences, widgetId)
                        val armed = TasksWidget.armedConfirmations[widgetId]
                        if (completed && widgetPreferences.completionGuard && armed != taskId) {
                            // W2 completion guard, first tap: arm and re-render so the row
                            // shows its green "Complete" chip. A second tap completes; if
                            // nothing happens within the window the chip reverts by itself.
                            // Un-completing is never guarded (it is the less destructive way).
                            TasksWidget.armedConfirmations[widgetId] = taskId
                            TasksWidget.renderAndUpdate(applicationContext, widgetId)
                            TasksWidget.widgetScope.launch {
                                kotlinx.coroutines.delay(TasksWidget.CONFIRM_TIMEOUT_MS)
                                if (TasksWidget.armedConfirmations[widgetId] == taskId) {
                                    TasksWidget.armedConfirmations.remove(widgetId)
                                    TasksWidget.renderAndUpdate(applicationContext, widgetId)
                                }
                            }
                        } else {
                            TasksWidget.armedConfirmations.remove(widgetId)
                            taskCompleter.setComplete(taskId, completed)
                            TasksWidget.renderAndUpdate(applicationContext, widgetId)
                        }
                    }
                }
                finish()
            }

            EDIT_TASK -> {
                val taskId = intent.getLongExtra(EXTRA_TASK_ID, 0L)
                Logger.d(tag = TAG) { "$action taskId=$taskId widgetId=$widgetId" }
                if (taskId > 0) {
                    lifecycleScope.launch(NonCancellable) {
                        val task = taskDao.fetch(taskId)
                        if (task != null && task.uuid != null) {
                            startActivity(
                                Intent(applicationContext, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                                    .putExtra(AndroidNotifier.EXTRA_TASK_ID, taskId),
                            )
                        }
                        finish()
                    }
                } else {
                    finish()
                }
            }

            OPEN_TASK_LIST -> {
                Logger.d(tag = TAG) { "$action widgetId=$widgetId" }
                startActivity(
                    Intent(applicationContext, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                )
                finish()
            }

            TOGGLE_SUBTASKS -> {
                val taskId = intent.getLongExtra(EXTRA_TASK_ID, 0L)
                val collapsed = intent.getBooleanExtra(EXTRA_COLLAPSED, false)
                Logger.d(tag = TAG) { "$action collapsed=$collapsed taskId=$taskId" }
                if (taskId > 0) {
                    lifecycleScope.launch(NonCancellable) {
                        taskSaver.setCollapsed(taskId, collapsed)
                        TasksWidget.renderAndUpdate(applicationContext, widgetId)
                    }
                }
                finish()
            }

            TOGGLE_GROUP -> {
                val group = intent.getLongExtra(EXTRA_GROUP, -1)
                val setCollapsed = intent.getBooleanExtra(EXTRA_COLLAPSED, false)
                Logger.d(tag = TAG) { "$action widgetId=$widgetId group=$group collapsed=$setCollapsed" }
                lifecycleScope.launch(NonCancellable) {
                    val widgetPreferences = WidgetPreferences(tasksPreferences, widgetId)
                    val collapsed = widgetPreferences.collapsed.toMutableSet()
                    if (setCollapsed) {
                        collapsed.add(group)
                    } else {
                        collapsed.remove(group)
                    }
                    widgetPreferences.collapsed = collapsed
                    TasksWidget.renderAndUpdate(applicationContext, widgetId)
                }
                finish()
            }

            else -> {
                Logger.e(tag = TAG) { "Unknown action $action" }
                finish()
            }
        }
    }

    companion object {
        private const val TAG = "WidgetClickActivity"
        const val COMPLETE_TASK = "COMPLETE_TASK"
        const val EDIT_TASK = "EDIT_TASK"
        const val OPEN_TASK_LIST = "OPEN_TASK_LIST"
        const val TOGGLE_SUBTASKS = "TOGGLE_SUBTASKS"
        const val TOGGLE_GROUP = "TOGGLE_GROUP"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_COLLAPSED = "extra_collapsed"
        const val EXTRA_COMPLETED = "extra_completed"
        const val EXTRA_GROUP = "extra_group"
        const val EXTRA_WIDGET = "extra_widget"
    }
}
