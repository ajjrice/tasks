package org.tasks

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.ext.android.inject
import org.koin.compose.KoinContext
import org.koin.compose.koinInject
import org.tasks.auth.TasksServerEnvironment
import org.tasks.data.dao.TaskDao
import org.tasks.notifications.AndroidNotifier
import org.tasks.service.UpgradeState

class MainActivity : ComponentActivity() {
    private val requestNotifications =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }

    private val taskRequests: TaskRequests by inject()
    private val widgetRequests: WidgetRequests by inject()
    private val taskDao: TaskDao by inject()
    private val upgradeState: UpgradeState by inject()
    private val appScope: CoroutineScope by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // SPEC-android-notifications.md: ask once per launch while ungranted (API 33+).
        // A permanent denial returns immediately without a dialog.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        enableEdgeToEdge()
        setContent {
            KoinContext {
                val serverEnv = koinInject<TasksServerEnvironment>()
                val scope = rememberCoroutineScope()
                var currentEnv by remember { mutableStateOf(serverEnv.currentEnvironment) }
                App(
                    openUrl = { url ->
                        val uri = url.toUri()
                        if (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) {
                            CustomTabsIntent.Builder()
                                .build()
                                .launchUrl(this@MainActivity, uri)
                        } else {
                            startActivity(Intent(Intent.ACTION_VIEW, uri))
                        }
                    },
                    environments = serverEnv.environments,
                    currentEnvironment = currentEnv,
                    onSelectEnvironment = { env ->
                        scope.launch {
                            serverEnv.setEnvironment(env)
                            currentEnv = env
                        }
                    },
                )
            }
        }
        handleNotificationTask(intent)
        handleWidgetNewTask(intent)
        handleWidgetSettings(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationTask(intent)
        handleWidgetNewTask(intent)
        handleWidgetSettings(intent)
    }

    /**
     * Notification tap: open the reminded task in the editor. App.kt consumes
     * TaskRequests.open once its collector is running (after DB upgrade), so
     * retry until it accepts; a tap that arrives before the app can answer
     * gets picked up within the retry window, and a tap with no answer at all
     * simply leaves the app at its previous screen.
     */
    private fun handleNotificationTask(intent: Intent?) {
        val taskId = intent?.getLongExtra(AndroidNotifier.EXTRA_TASK_ID, -1L)?.takeIf { it > 0 }
            ?: return
        appScope.launch {
            upgradeState.awaitReady("Notification deep link")
            val task = taskDao.fetch(taskId) ?: return@launch
            val destination = TaskEditDestination(
                taskId = task.id,
                remoteId = task.remoteId ?: return@launch,
            )
            withTimeoutOrNull(10_000) {
                while (!taskRequests.open(destination)) {
                    delay(250)
                }
            }
        }
    }

    /**
     * Widget "+" tap: open the editor for a new task in the widget's list.
     * The extra carries the FilterPreferenceCodec-encoded filter; App.kt
     * decodes it when its collector is up, so retry until accepted, then drop
     * the extra so a rotation does not re-open the editor.
     */
    private fun handleWidgetNewTask(intent: Intent?) {
        val encoded = intent?.getStringExtra(EXTRA_WIDGET_NEW_TASK) ?: return
        intent.removeExtra(EXTRA_WIDGET_NEW_TASK)
        appScope.launch {
            upgradeState.awaitReady("Widget new-task request")
            withTimeoutOrNull(10_000) {
                while (!widgetRequests.requestNewTask(encoded)) {
                    delay(250)
                }
            }
        }
    }

    /**
     * Widget gear tap: open the widget's settings pane. Same retry-until-accepted
     * handshake as the new-task request — App.kt's collector owns the dialog state.
     */
    private fun handleWidgetSettings(intent: Intent?) {
        val widgetId = intent?.getIntExtra(EXTRA_WIDGET_SETTINGS, -1)?.takeIf { it >= 0 } ?: return
        intent.removeExtra(EXTRA_WIDGET_SETTINGS)
        appScope.launch {
            upgradeState.awaitReady("Widget settings request")
            withTimeoutOrNull(10_000) {
                while (!widgetRequests.requestSettings(widgetId.toString())) {
                    delay(250)
                }
            }
        }
    }

    companion object {
        const val EXTRA_WIDGET_NEW_TASK = "extra_widget_new_task"
        const val EXTRA_WIDGET_SETTINGS = "extra_widget_settings"
    }
}
