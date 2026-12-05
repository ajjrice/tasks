package org.tasks.compose.settings

import org.tasks.themes.TasksIcons
import org.tasks.compose.components.SymbolIcon
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.tasks.caldav.settings.SettingsSyncLog
import org.tasks.preferences.TasksPreferences
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.back
import tasks.kmp.generated.resources.debug
import tasks.kmp.generated.resources.debug_unlock_pro
import tasks.kmp.generated.resources.settings_sync_log
import tasks.kmp.generated.resources.settings_sync_log_empty
import tasks.kmp.generated.resources.settings_sync_log_refresh

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DebugSettingsDetail(
    onNavigateBack: () -> Unit,
) {
    val tasksPreferences = koinInject<TasksPreferences>()
    val syncLog = koinInject<SettingsSyncLog>()
    val scope = rememberCoroutineScope()
    val unlockPro by tasksPreferences
        .flow(TasksPreferences.debugPro, false)
        .collectAsState(initial = false)
    var logRefresh by remember { mutableIntStateOf(0) }
    val logLines = remember(logRefresh) { syncLog.snapshot() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(Res.string.debug)) },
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(modifier = Modifier.height(SettingsContentPadding))

            Column(
                modifier = Modifier.padding(horizontal = SettingsContentPadding),
                verticalArrangement = Arrangement.spacedBy(SettingsCardGap),
            ) {
                SettingsItemCard(position = CardPosition.Only) {
                    SwitchPreferenceRow(
                        title = stringResource(Res.string.debug_unlock_pro),
                        checked = unlockPro,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                tasksPreferences.set(TasksPreferences.debugPro, enabled)
                            }
                        },
                    )
                }

                Text(
                    text = stringResource(Res.string.settings_sync_log).uppercase(),
                    style = MaterialTheme.typography.labelMedium.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.8.sp,
                    ),
                )

                SettingsItemCard(position = CardPosition.Only) {
                    Column {
                        PreferenceRow(
                            title = stringResource(Res.string.settings_sync_log_refresh),
                            onClick = { logRefresh++ },
                        )
                        if (logLines.isEmpty()) {
                            Text(
                                text = stringResource(Res.string.settings_sync_log_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(
                                    horizontal = SettingsContentPadding,
                                    vertical = SettingsRowPadding,
                                ),
                            )
                        } else {
                            logLines.forEach { line ->
                                Text(
                                    text = "${formatSyncLogTime(line.atMs)} [${line.lane}] ${line.level.name} ${line.text}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = when (line.level) {
                                        SettingsSyncLog.Level.ERROR -> MaterialTheme.colorScheme.error
                                        SettingsSyncLog.Level.WARN -> MaterialTheme.colorScheme.tertiary
                                        SettingsSyncLog.Level.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(
                                        horizontal = SettingsContentPadding,
                                        vertical = 2.dp,
                                    ),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(SettingsContentPadding))
        }
    }
}

private fun formatSyncLogTime(atMs: Long): String {
    val dt = Instant.fromEpochMilliseconds(atMs).toLocalDateTime(TimeZone.currentSystemDefault())
    fun p(v: Int) = v.toString().padStart(2, '0')
    return "${p(dt.monthNumber)}-${p(dt.dayOfMonth)} ${p(dt.hour)}:${p(dt.minute)}:${p(dt.second)}"
}
