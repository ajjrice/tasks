package org.tasks.widget

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.koin.compose.KoinContext
import org.koin.compose.koinInject
import org.tasks.compose.widget.WidgetSettingsScreen
import org.tasks.kmp.org.tasks.themes.ColorProvider.BLUE_500
import org.tasks.preferences.TasksPreferences
import org.tasks.themes.BaseTheme
import org.tasks.themes.TasksTheme

/**
 * Legacy-style widget settings: the widget gear launches this activity directly
 * (no trip through the main app), scoped to the tapped widget's id. Closing it
 * returns to wherever the user was. Per-widget by construction — the id rides on
 * the intent and every read/write goes through WidgetPreferences' "widget_<id>_"
 * prefix, so two widgets can show different lists with different styles.
 */
class WidgetSettingsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val widgetId = intent.getIntExtra(EXTRA_WIDGET, -1)
        if (widgetId < 0) {
            finish()
            return
        }
        setContent {
            KoinContext {
                val tasksPreferences = koinInject<TasksPreferences>()
                // Seed synchronously from the stored theme so the first frame matches
                // the app, then follow the flow like App.kt does.
                val seededTheme = remember {
                    runBlocking { tasksPreferences.get(TasksPreferences.theme, BaseTheme.DEFAULT) }
                }
                val seededColor = remember {
                    runBlocking { tasksPreferences.get(TasksPreferences.themeColor, BLUE_500) }
                }
                val theme by remember {
                    tasksPreferences.flow(TasksPreferences.theme, seededTheme)
                }.collectAsState(initial = seededTheme)
                val color by remember {
                    tasksPreferences.flow(TasksPreferences.themeColor, seededColor)
                }.collectAsState(initial = seededColor)
                TasksTheme(theme = theme, primary = color) {
                    WidgetSettingsScreen(
                        widgetId = widgetId.toString(),
                        onDismiss = { finish() },
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_WIDGET = "extra_widget"
    }
}
