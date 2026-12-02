package org.tasks.compose.settings

import org.tasks.themes.TasksIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.tasks.kmp.formatTime
import org.tasks.preferences.TtsSubstitution
import org.tasks.time.DateTimeUtils2.currentTimeMillis
import org.tasks.time.withMillisOfDay
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.EPr_voiceRemindersEnabled_desc_enabled
import tasks.kmp.generated.resources.EPr_voiceRemindersEnabled_title
import tasks.kmp.generated.resources.add_default_reminders
import tasks.kmp.generated.resources.bundle_notifications
import tasks.kmp.generated.resources.bundle_notifications_summary
import tasks.kmp.generated.resources.completion_sound
import tasks.kmp.generated.resources.default_reminder
import tasks.kmp.generated.resources.disable_battery_optimizations
import tasks.kmp.generated.resources.enabled
import tasks.kmp.generated.resources.more_settings
import tasks.kmp.generated.resources.notification_disable_battery_optimizations_description
import tasks.kmp.generated.resources.notification_troubleshooting_summary
import tasks.kmp.generated.resources.notifications
import tasks.kmp.generated.resources.notification_ordering_section
import tasks.kmp.generated.resources.notification_grouping_drill
import tasks.kmp.generated.resources.notification_grouping_off
import tasks.kmp.generated.resources.notification_grouping_title
import tasks.kmp.generated.resources.notification_group_order_root
import tasks.kmp.generated.resources.notification_group_order_title
import tasks.kmp.generated.resources.notification_group_order_urgent
import tasks.kmp.generated.resources.notification_order_overdue
import tasks.kmp.generated.resources.notification_order_priority
import tasks.kmp.generated.resources.notification_order_title
import tasks.kmp.generated.resources.notification_separator_dialog_hint
import tasks.kmp.generated.resources.notification_separator_none
import tasks.kmp.generated.resources.notification_separator_title
import tasks.kmp.generated.resources.notification_snooze_urgency_summary
import tasks.kmp.generated.resources.notification_snooze_urgency_title
import tasks.kmp.generated.resources.persistent_notifications
import tasks.kmp.generated.resources.persistent_notifications_description
import org.tasks.notifications.NotificationGroupOrder
import org.tasks.notifications.NotificationGrouping
import org.tasks.notifications.NotificationOrder
import tasks.kmp.generated.resources.quiet_hours
import tasks.kmp.generated.resources.quiet_hours_in_effect
import tasks.kmp.generated.resources.quiet_hours_summary
import tasks.kmp.generated.resources.rmd_EPr_quiet_hours_end_title
import tasks.kmp.generated.resources.rmd_EPr_quiet_hours_start_title
import tasks.kmp.generated.resources.rmd_EPr_rmd_time_title
import tasks.kmp.generated.resources.rmd_time_enabled_off
import tasks.kmp.generated.resources.rmd_time_enabled_on
import tasks.kmp.generated.resources.swipe_to_snooze_description
import tasks.kmp.generated.resources.swipe_to_snooze_time_1_hour
import tasks.kmp.generated.resources.swipe_to_snooze_time_15_minutes
import tasks.kmp.generated.resources.swipe_to_snooze_time_24_hours
import tasks.kmp.generated.resources.swipe_to_snooze_time_30_minutes
import tasks.kmp.generated.resources.swipe_to_snooze_time_description
import tasks.kmp.generated.resources.swipe_to_snooze_time_immediately
import tasks.kmp.generated.resources.swipe_to_snooze_title
import tasks.kmp.generated.resources.save
import tasks.kmp.generated.resources.cancel
import tasks.kmp.generated.resources.tts_add_substitution
import tasks.kmp.generated.resources.tts_substitution_spoken
import tasks.kmp.generated.resources.tts_substitution_written
import tasks.kmp.generated.resources.tts_substitutions
import tasks.kmp.generated.resources.tts_substitutions_count
import tasks.kmp.generated.resources.tts_substitutions_summary
import tasks.kmp.generated.resources.troubleshooting
import tasks.kmp.generated.resources.voice_announce_time_date_summary
import tasks.kmp.generated.resources.voice_announce_time_date_title
import tasks.kmp.generated.resources.voice_max_duration_title
import tasks.kmp.generated.resources.wearable_notifications
import tasks.kmp.generated.resources.wearable_notifications_summary

val SnoozeTimes: List<Pair<Int, StringResource>> = listOf(
    0 to Res.string.swipe_to_snooze_time_immediately,
    15 to Res.string.swipe_to_snooze_time_15_minutes,
    30 to Res.string.swipe_to_snooze_time_30_minutes,
    60 to Res.string.swipe_to_snooze_time_1_hour,
    1440 to Res.string.swipe_to_snooze_time_24_hours,
)

private fun snoozeLabel(minutes: Int): StringResource =
    SnoozeTimes.firstOrNull { it.first == minutes }?.second ?: SnoozeTimes.first().second

/** Slider positions for "max voice duration": 5s..3min in 5s steps. */
private val VoiceDurationSteps = (5..180 step 5).toList()

/** Human label for a duration in seconds: "45 s", "2 min", "2 min 30 s". */
fun voiceDurationLabel(seconds: Int): String {
    val minutes = seconds / 60
    val rest = seconds % 60
    return when {
        minutes == 0 -> "$seconds s"
        rest == 0 -> "$minutes min"
        else -> "$minutes min $rest s"
    }
}

private fun timeSummary(millisOfDay: Int, is24HourFormat: Boolean): String =
    formatTime(currentTimeMillis().withMillisOfDay(millisOfDay), is24HourFormat)

@Composable
fun NotificationsScreen(
    is24HourFormat: Boolean,
    isCurrentlyQuietHours: Boolean,
    showTroubleshooting: Boolean,
    showBatteryOptimization: Boolean,
    showNotificationsEnabled: Boolean,
    showCompletionSound: Boolean,
    completionSoundName: String,
    showOngoingNotifications: Boolean,
    showBundleNotifications: Boolean,
    showVoiceReminders: Boolean,
    showTtsSubstitutions: Boolean,
    ttsSubstitutions: List<TtsSubstitution>,
    showSystemNotificationSettings: Boolean,
    moreSettingsSummary: String?,
    showSwipeToSnooze: Boolean,
    notificationsEnabled: Boolean,
    persistentEnabled: Boolean,
    wearableEnabled: Boolean,
    bundleEnabled: Boolean,
    voiceEnabled: Boolean,
    swipeToSnoozeEnabled: Boolean,
    swipeToSnoozeMinutes: Int,
    defaultRemindersEnabled: Boolean,
    defaultReminderTime: Int,
    quietHoursEnabled: Boolean,
    quietHoursStart: Int,
    quietHoursEnd: Int,
    notificationOrder: Int,
    notificationGrouping: Int,
    notificationGroupOrder: Int,
    notificationSnoozeUrgency: Boolean,
    notificationVoiceSeparator: String,
    voiceMaxDurationSeconds: Int,
    voiceAnnounceTimeDate: Boolean,
    onTroubleshooting: () -> Unit,
    onBatteryOptimization: () -> Unit,
    onNotificationsEnabled: (Boolean) -> Unit,
    onCompletionSound: () -> Unit,
    onPersistent: (Boolean) -> Unit,
    onWearable: (Boolean) -> Unit,
    onBundle: (Boolean) -> Unit,
    onVoice: (Boolean) -> Unit,
    onTtsSubstitutions: () -> Unit,
    onMoreSettings: () -> Unit,
    onSwipeToSnooze: (Boolean) -> Unit,
    onSnoozeTime: () -> Unit,
    onDefaultReminders: (Boolean) -> Unit,
    onReminderTime: () -> Unit,
    onQuietHours: (Boolean) -> Unit,
    onQuietStart: () -> Unit,
    onQuietEnd: () -> Unit,
    onNotificationOrder: () -> Unit,
    onNotificationGrouping: () -> Unit,
    onNotificationGroupOrder: () -> Unit,
    onNotificationSnoozeUrgency: (Boolean) -> Unit,
    onNotificationVoiceSeparator: () -> Unit,
    onVoiceMaxDuration: (Int) -> Unit,
    onVoiceAnnounceTimeDate: (Boolean) -> Unit,
    bottomInsets: @Composable () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
    ) {
        Spacer(modifier = Modifier.height(SettingsContentPadding))

        if (isCurrentlyQuietHours) {
            DangerCard(
                icon = TasksIcons.NOTIFICATIONS_OFF,
                title = stringResource(Res.string.quiet_hours_in_effect),
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = SettingsContentPadding),
            )
            Spacer(modifier = Modifier.height(SettingsContentPadding))
        }

        CardGroup(
            listOfNotNull(
                TroubleshootingRow.TROUBLESHOOTING.takeIf { showTroubleshooting },
                TroubleshootingRow.BATTERY_OPTIMIZATION.takeIf { showBatteryOptimization },
            )
        ) { row ->
            when (row) {
                TroubleshootingRow.TROUBLESHOOTING ->
                    PreferenceRow(
                        title = stringResource(Res.string.troubleshooting),
                        summary = stringResource(Res.string.notification_troubleshooting_summary),
                        icon = TasksIcons.OPEN_IN_NEW,
                        onClick = onTroubleshooting,
                    )
                TroubleshootingRow.BATTERY_OPTIMIZATION ->
                    PreferenceRow(
                        title = stringResource(Res.string.disable_battery_optimizations),
                        summary = stringResource(Res.string.notification_disable_battery_optimizations_description),
                        icon = TasksIcons.OPEN_IN_NEW,
                        onClick = onBatteryOptimization,
                    )
            }
        }

        CardGroup(
            listOfNotNull(
                NotificationRow.ENABLED.takeIf { showNotificationsEnabled },
                NotificationRow.COMPLETION_SOUND.takeIf { showCompletionSound },
                NotificationRow.PERSISTENT.takeIf { showOngoingNotifications },
                NotificationRow.WEARABLE.takeIf { showOngoingNotifications },
                NotificationRow.BUNDLE.takeIf { showBundleNotifications },
                NotificationRow.VOICE.takeIf { showVoiceReminders },
                NotificationRow.VOICE_ANNOUNCE.takeIf { voiceEnabled },
                NotificationRow.VOICE_MAX.takeIf { voiceEnabled },
                NotificationRow.TTS_SUBSTITUTIONS.takeIf { showTtsSubstitutions },
            )
        ) { row ->
            when (row) {
                NotificationRow.ENABLED ->
                    SwitchPreferenceRow(
                        title = stringResource(Res.string.notifications),
                        checked = notificationsEnabled,
                        onCheckedChange = onNotificationsEnabled,
                    )
                NotificationRow.COMPLETION_SOUND ->
                    PreferenceRow(
                        title = stringResource(Res.string.completion_sound),
                        summary = completionSoundName,
                        onClick = onCompletionSound,
                    )
                NotificationRow.PERSISTENT ->
                    SwitchPreferenceRow(
                        title = stringResource(Res.string.persistent_notifications),
                        summary = stringResource(Res.string.persistent_notifications_description),
                        checked = persistentEnabled,
                        onCheckedChange = onPersistent,
                    )
                NotificationRow.WEARABLE ->
                    SwitchPreferenceRow(
                        title = stringResource(Res.string.wearable_notifications),
                        summary = stringResource(Res.string.wearable_notifications_summary),
                        checked = wearableEnabled,
                        onCheckedChange = onWearable,
                    )
                NotificationRow.BUNDLE ->
                    SwitchPreferenceRow(
                        title = stringResource(Res.string.bundle_notifications),
                        summary = stringResource(Res.string.bundle_notifications_summary),
                        checked = bundleEnabled,
                        onCheckedChange = onBundle,
                    )
                NotificationRow.VOICE ->
                    SwitchPreferenceRow(
                        title = stringResource(Res.string.EPr_voiceRemindersEnabled_title),
                        summary = stringResource(Res.string.EPr_voiceRemindersEnabled_desc_enabled),
                        checked = voiceEnabled,
                        onCheckedChange = onVoice,
                    )
                NotificationRow.VOICE_ANNOUNCE ->
                    SwitchPreferenceRow(
                        title = stringResource(Res.string.voice_announce_time_date_title),
                        summary = stringResource(Res.string.voice_announce_time_date_summary),
                        checked = voiceAnnounceTimeDate,
                        onCheckedChange = onVoiceAnnounceTimeDate,
                    )
                NotificationRow.VOICE_MAX ->
                    DurationSliderRow(
                        title = stringResource(Res.string.voice_max_duration_title),
                        seconds = voiceMaxDurationSeconds,
                        onValueChange = onVoiceMaxDuration,
                    )
                NotificationRow.TTS_SUBSTITUTIONS ->
                    PreferenceRow(
                        title = stringResource(Res.string.tts_substitutions),
                        summary = if (ttsSubstitutions.isEmpty()) {
                            stringResource(Res.string.tts_substitutions_summary)
                        } else {
                            stringResource(Res.string.tts_substitutions_count, ttsSubstitutions.size)
                        },
                        onClick = onTtsSubstitutions,
                    )
            }
        }

        if (showSystemNotificationSettings) {
            SettingsItemCard(modifier = Modifier.padding(horizontal = SettingsContentPadding)) {
                PreferenceRow(
                    title = stringResource(Res.string.more_settings),
                    summary = moreSettingsSummary,
                    icon = TasksIcons.OPEN_IN_NEW,
                    onClick = onMoreSettings,
                )
            }
        }

        SectionHeader(
            stringResource(Res.string.default_reminder),
            modifier = Modifier.padding(horizontal = SettingsContentPadding),
        )
        Column(
            modifier = Modifier.padding(horizontal = SettingsContentPadding),
            verticalArrangement = Arrangement.spacedBy(SettingsCardGap),
        ) {
            SettingsItemCard(position = CardPosition.First) {
                SwitchPreferenceRow(
                    title = stringResource(Res.string.add_default_reminders),
                    summary = if (defaultRemindersEnabled)
                        stringResource(Res.string.rmd_time_enabled_on)
                    else
                        stringResource(Res.string.rmd_time_enabled_off),
                    checked = defaultRemindersEnabled,
                    onCheckedChange = onDefaultReminders,
                )
            }
            SettingsItemCard(position = CardPosition.Last) {
                PreferenceRow(
                    title = stringResource(Res.string.rmd_EPr_rmd_time_title),
                    summary = timeSummary(defaultReminderTime, is24HourFormat),
                    onClick = onReminderTime,
                )
            }
        }

        if (showSwipeToSnooze) {
            SectionHeader(
                stringResource(Res.string.swipe_to_snooze_title),
                modifier = Modifier.padding(horizontal = SettingsContentPadding),
            )
            Column(
                modifier = Modifier.padding(horizontal = SettingsContentPadding),
                verticalArrangement = Arrangement.spacedBy(SettingsCardGap),
            ) {
                SettingsItemCard(position = CardPosition.First) {
                    SwitchPreferenceRow(
                        title = stringResource(Res.string.enabled),
                        checked = swipeToSnoozeEnabled,
                        onCheckedChange = onSwipeToSnooze,
                    )
                }
                SettingsItemCard(position = CardPosition.Last) {
                    PreferenceRow(
                        title = stringResource(Res.string.swipe_to_snooze_description),
                        summary = stringResource(
                            Res.string.swipe_to_snooze_time_description,
                            stringResource(snoozeLabel(swipeToSnoozeMinutes)),
                        ),
                        enabled = swipeToSnoozeEnabled,
                        onClick = onSnoozeTime,
                    )
                }
            }
        }

        SectionHeader(
            stringResource(Res.string.notification_ordering_section),
            modifier = Modifier.padding(horizontal = SettingsContentPadding),
        )
        CardGroup(
            listOf(
                OrderingRow.ORDER,
                OrderingRow.GROUPING,
                OrderingRow.GROUP_ORDER,
                OrderingRow.SNOOZE,
                OrderingRow.SEPARATOR,
            )
        ) { row ->
            when (row) {
                OrderingRow.ORDER ->
                    PreferenceRow(
                        title = stringResource(Res.string.notification_order_title),
                        summary = if (notificationOrder == NotificationOrder.PRIORITY_FIRST) {
                            stringResource(Res.string.notification_order_priority)
                        } else {
                            stringResource(Res.string.notification_order_overdue)
                        },
                        onClick = onNotificationOrder,
                    )
                OrderingRow.GROUPING ->
                    PreferenceRow(
                        title = stringResource(Res.string.notification_grouping_title),
                        summary = if (notificationGrouping == NotificationGrouping.DRILL_DOWN) {
                            stringResource(Res.string.notification_grouping_drill)
                        } else {
                            stringResource(Res.string.notification_grouping_off)
                        },
                        onClick = onNotificationGrouping,
                    )
                OrderingRow.GROUP_ORDER ->
                    PreferenceRow(
                        title = stringResource(Res.string.notification_group_order_title),
                        summary = if (notificationGroupOrder == NotificationGroupOrder.GROUP_ROOT) {
                            stringResource(Res.string.notification_group_order_root)
                        } else {
                            stringResource(Res.string.notification_group_order_urgent)
                        },
                        enabled = notificationGrouping == NotificationGrouping.DRILL_DOWN,
                        onClick = onNotificationGroupOrder,
                    )
                OrderingRow.SNOOZE ->
                    SwitchPreferenceRow(
                        title = stringResource(Res.string.notification_snooze_urgency_title),
                        summary = stringResource(Res.string.notification_snooze_urgency_summary),
                        checked = notificationSnoozeUrgency,
                        onCheckedChange = onNotificationSnoozeUrgency,
                    )
                OrderingRow.SEPARATOR ->
                    PreferenceRow(
                        title = stringResource(Res.string.notification_separator_title),
                        summary = notificationVoiceSeparator.ifBlank {
                            stringResource(Res.string.notification_separator_none)
                        },
                        onClick = onNotificationVoiceSeparator,
                    )
            }
        }

        SectionHeader(
            stringResource(Res.string.quiet_hours),
            modifier = Modifier.padding(horizontal = SettingsContentPadding),
        )
        Column(
            modifier = Modifier.padding(horizontal = SettingsContentPadding),
            verticalArrangement = Arrangement.spacedBy(SettingsCardGap),
        ) {
            SettingsItemCard(position = CardPosition.First) {
                SwitchPreferenceRow(
                    title = stringResource(Res.string.enabled),
                    summary = stringResource(Res.string.quiet_hours_summary),
                    checked = quietHoursEnabled,
                    onCheckedChange = onQuietHours,
                )
            }
            SettingsItemCard(position = CardPosition.Middle) {
                PreferenceRow(
                    title = stringResource(Res.string.rmd_EPr_quiet_hours_start_title),
                    summary = timeSummary(quietHoursStart, is24HourFormat),
                    enabled = quietHoursEnabled,
                    onClick = onQuietStart,
                )
            }
            SettingsItemCard(position = CardPosition.Last) {
                PreferenceRow(
                    title = stringResource(Res.string.rmd_EPr_quiet_hours_end_title),
                    summary = timeSummary(quietHoursEnd, is24HourFormat),
                    enabled = quietHoursEnabled,
                    onClick = onQuietEnd,
                )
            }
        }

        Spacer(modifier = Modifier.height(SettingsContentPadding))
        bottomInsets()
    }
}

private enum class TroubleshootingRow {
    TROUBLESHOOTING,
    BATTERY_OPTIMIZATION,
}

private enum class NotificationRow {
    ENABLED,
    COMPLETION_SOUND,
    PERSISTENT,
    WEARABLE,
    BUNDLE,
    VOICE,
    VOICE_ANNOUNCE,
    VOICE_MAX,
    TTS_SUBSTITUTIONS,
}

private enum class OrderingRow {
    ORDER,
    GROUPING,
    GROUP_ORDER,
    SNOOZE,
    SEPARATOR,
}

@Composable
private fun <T : Any> CardGroup(rows: List<T>, row: @Composable (T) -> Unit) {
    if (rows.isEmpty()) return
    Column(
        modifier = Modifier.padding(horizontal = SettingsContentPadding),
        verticalArrangement = Arrangement.spacedBy(SettingsCardGap),
    ) {
        rows.forEachIndexed { index, item ->
            key(item) {
                SettingsItemCard(position = CardPosition.forIndex(index, rows.size)) {
                    row(item)
                }
            }
        }
    }
    Spacer(modifier = Modifier.height(SettingsContentPadding))
}

@Composable
private fun DurationSliderRow(
    title: String,
    seconds: Int,
    onValueChange: (Int) -> Unit,
) {
    // Discrete 5s steps (5s..3min); the shared SliderPreferenceRow renders a
    // tick per integer which is unusable over a 175-wide range.
    val index = VoiceDurationSteps.indexOf(seconds).takeIf { it >= 0 } ?: 2
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = SettingsContentPadding + SettingsIconSize + SettingsContentPadding,
                end = SettingsContentPadding,
                top = SettingsRowPadding,
                bottom = SettingsRowPadding,
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = voiceDurationLabel(VoiceDurationSteps.getOrElse(index) { seconds }),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = index.toFloat(),
            onValueChange = { onValueChange(VoiceDurationSteps[it.roundToInt().coerceIn(0, VoiceDurationSteps.lastIndex)]) },
            valueRange = 0f..VoiceDurationSteps.lastIndex.toFloat(),
            steps = VoiceDurationSteps.lastIndex - 1,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
fun VoiceSeparatorDialog(
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.notification_separator_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(Res.string.notification_separator_dialog_hint),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(modifier = Modifier.height(12.dp))
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outline,
                            RoundedCornerShape(4.dp),
                        )
                        .padding(12.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draft) }) {
                Text(stringResource(Res.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}

@Composable
fun OrderingOptionsDialog(
    title: String,
    options: List<Pair<Int, StringResource>>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = value == selected,
                                role = Role.RadioButton,
                                onClick = { onSelect(value) },
                            )
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = value == selected,
                            onClick = null,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(label),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        },
        confirmButton = {},
    )
}

@Composable
fun SnoozeTimeDialog(
    selected: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.swipe_to_snooze_description)) },
        text = {
            Column {
                SnoozeTimes.forEach { (minutes, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = minutes == selected,
                                role = Role.RadioButton,
                                onClick = { onSelect(minutes) },
                            )
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = minutes == selected,
                            onClick = null,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(label),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        },
        confirmButton = {},
    )
}
