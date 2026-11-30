package org.tasks.compose.settings

import org.tasks.themes.TasksIcons
import org.tasks.compose.components.SymbolIcon
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.tasks.preferences.TasksPreferences
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.back
import tasks.kmp.generated.resources.date_and_time

/**
 * Date and time settings pane. Both flags persist through [TasksPreferences];
 * the App-root collector mirrors them into the global DateFormatPreferences,
 * so every formatted surface updates live without additional plumbing here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateAndTimeDetail(
    onNavigateBack: () -> Unit,
    tasksPreferences: TasksPreferences = koinInject(),
) {
    val scope = rememberCoroutineScope()
    val alwaysDisplayFullDate by remember {
        tasksPreferences.flow(TasksPreferences.alwaysDisplayFullDate, false)
    }.collectAsState(initial = false)
    val timeBlindLabels by remember {
        tasksPreferences.flow(TasksPreferences.timeBlindLabels, false)
    }.collectAsState(initial = false)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.date_and_time)) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        SymbolIcon(
                            name = TasksIcons.ARROW_BACK,
                            contentDescription = stringResource(Res.string.back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            DateAndTimeScreen(
                alwaysDisplayFullDate = alwaysDisplayFullDate,
                timeBlindLabels = timeBlindLabels,
                onAlwaysDisplayFullDate = { value ->
                    scope.launch { tasksPreferences.set(TasksPreferences.alwaysDisplayFullDate, value) }
                },
                onTimeBlindLabels = { value ->
                    scope.launch { tasksPreferences.set(TasksPreferences.timeBlindLabels, value) }
                },
            )
        }
    }
}
