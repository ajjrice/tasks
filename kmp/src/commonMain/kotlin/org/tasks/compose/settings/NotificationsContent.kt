package org.tasks.compose.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import org.tasks.notifications.NotificationGroupOrder
import org.tasks.notifications.NotificationGrouping
import org.tasks.notifications.NotificationOrder
import org.tasks.TasksUrls
import org.tasks.compose.pickers.TimePickerDialog
import org.tasks.viewmodel.NotificationsViewModel
import org.tasks.viewmodel.NotificationsViewModel.OrderingDialog
import org.tasks.viewmodel.NotificationsViewModel.TimePickerTarget
import tasks.kmp.generated.resources.Res
import tasks.kmp.generated.resources.notification_grouping_drill
import tasks.kmp.generated.resources.notification_grouping_off
import tasks.kmp.generated.resources.notification_grouping_title
import tasks.kmp.generated.resources.notification_group_order_root
import tasks.kmp.generated.resources.notification_group_order_title
import tasks.kmp.generated.resources.notification_group_order_urgent
import tasks.kmp.generated.resources.notification_separator_dialog_hint
import tasks.kmp.generated.resources.notification_separator_none
import tasks.kmp.generated.resources.notification_separator_title
import tasks.kmp.generated.resources.notification_order_overdue
import tasks.kmp.generated.resources.notification_order_priority
import tasks.kmp.generated.resources.notification_order_title

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsContent(
    viewModel: NotificationsViewModel,
    is24HourFormat: Boolean,
    openUri: (String) -> Unit,
    onBatteryOptimization: (() -> Unit)? = null,
    onCompletionSound: (() -> Unit)? = null,
    onMoreSettings: (() -> Unit)? = null,
    moreSettingsSummary: String? = null,
    bottomInsets: @Composable () -> Unit = {},
) {
    if (!viewModel.loaded) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        return
    }
    val settings = viewModel.settings
    NotificationsScreen(
        is24HourFormat = is24HourFormat,
        isCurrentlyQuietHours = viewModel.isCurrentlyQuietHours,
        showTroubleshooting = viewModel.showTroubleshooting,
        showBatteryOptimization = viewModel.showBatteryOptimization,
        showNotificationsEnabled = viewModel.showNotificationsEnabled,
        showCompletionSound = viewModel.showCompletionSound,
        completionSoundName = viewModel.completionSoundName,
        showOngoingNotifications = viewModel.showOngoingNotifications,
        showBundleNotifications = viewModel.showBundleNotifications,
        showVoiceReminders = viewModel.showVoiceReminders,
        showTtsSubstitutions = viewModel.showVoiceReminders,
        ttsSubstitutions = settings.ttsSubstitutions,
        showSystemNotificationSettings = viewModel.showSystemNotificationSettings,
        moreSettingsSummary = moreSettingsSummary,
        showSwipeToSnooze = viewModel.showSwipeToSnooze,
        notificationsEnabled = settings.notificationsEnabled,
        persistentEnabled = settings.persistentNotifications,
        wearableEnabled = settings.wearableNotifications,
        bundleEnabled = settings.bundleNotifications,
        voiceEnabled = settings.voiceReminders,
        swipeToSnoozeEnabled = settings.swipeToSnoozeEnabled,
        swipeToSnoozeMinutes = settings.swipeToSnoozeMinutes,
        defaultRemindersEnabled = settings.defaultRemindersEnabled,
        defaultReminderTime = settings.defaultReminderTime,
        quietHoursEnabled = settings.quietHoursEnabled,
        quietHoursStart = settings.quietHoursStart,
        quietHoursEnd = settings.quietHoursEnd,
        notificationOrder = settings.notificationOrder,
        notificationGrouping = settings.notificationGrouping,
        notificationGroupOrder = settings.notificationGroupOrder,
        notificationSnoozeUrgency = settings.notificationSnoozeUrgency,
        notificationVoiceSeparator = settings.notificationVoiceSeparator,
        voiceMaxDurationSeconds = settings.voiceMaxDurationSeconds,
        voiceAnnounceTimeDate = settings.voiceAnnounceTimeDate,
        onTroubleshooting = { openUri(TasksUrls.NOTIFICATIONS) },
        onBatteryOptimization = { onBatteryOptimization?.invoke() },
        onNotificationsEnabled = { viewModel.updateNotificationsEnabled(it) },
        onCompletionSound = { onCompletionSound?.invoke() },
        onPersistent = { viewModel.updatePersistent(it) },
        onWearable = { viewModel.updateWearable(it) },
        onBundle = { viewModel.updateBundle(it) },
        onVoice = { viewModel.updateVoice(it) },
        onTtsSubstitutions = { viewModel.openTtsSubstitutionsDialog() },
        onMoreSettings = { onMoreSettings?.invoke() },
        onSwipeToSnooze = { viewModel.updateSwipeToSnooze(it) },
        onSnoozeTime = { viewModel.openSnoozeDialog() },
        onDefaultReminders = { viewModel.updateDefaultReminders(it) },
        onReminderTime = { viewModel.openTimePicker(TimePickerTarget.DEFAULT_REMINDER) },
        onQuietHours = { viewModel.updateQuietHours(it) },
        onQuietStart = { viewModel.openTimePicker(TimePickerTarget.QUIET_HOURS_START) },
        onQuietEnd = { viewModel.openTimePicker(TimePickerTarget.QUIET_HOURS_END) },
        onNotificationOrder = { viewModel.openOrderingDialog(OrderingDialog.ORDER) },
        onNotificationGrouping = { viewModel.openOrderingDialog(OrderingDialog.GROUPING) },
        onNotificationGroupOrder = { viewModel.openOrderingDialog(OrderingDialog.GROUP_ORDER) },
        onNotificationSnoozeUrgency = { viewModel.updateNotificationSnoozeUrgency(it) },
        onNotificationVoiceSeparator = { viewModel.openSeparatorDialog() },
        onVoiceMaxDuration = { viewModel.updateVoiceMaxDuration(it) },
        onVoiceAnnounceTimeDate = { viewModel.updateVoiceAnnounceTimeDate(it) },
        bottomInsets = bottomInsets,
    )

    if (viewModel.showTtsSubstitutionsDialog) {
        TtsSubstitutionsDialog(
            initial = settings.ttsSubstitutions,
            onSave = { viewModel.updateTtsSubstitutions(it) },
            onDismiss = { viewModel.dismissTtsSubstitutionsDialog() },
        )
    }

    when (viewModel.orderingDialogTarget) {
        OrderingDialog.ORDER -> OrderingOptionsDialog(
            title = stringResource(Res.string.notification_order_title),
            options = listOf(
                NotificationOrder.OVERDUE_FIRST to Res.string.notification_order_overdue,
                NotificationOrder.PRIORITY_FIRST to Res.string.notification_order_priority,
            ),
            selected = settings.notificationOrder,
            onSelect = { viewModel.updateNotificationOrder(it) },
            onDismiss = { viewModel.dismissOrderingDialog() },
        )
        OrderingDialog.GROUPING -> OrderingOptionsDialog(
            title = stringResource(Res.string.notification_grouping_title),
            options = listOf(
                NotificationGrouping.OFF to Res.string.notification_grouping_off,
                NotificationGrouping.DRILL_DOWN to Res.string.notification_grouping_drill,
            ),
            selected = settings.notificationGrouping,
            onSelect = { viewModel.updateNotificationGrouping(it) },
            onDismiss = { viewModel.dismissOrderingDialog() },
        )
        OrderingDialog.GROUP_ORDER -> OrderingOptionsDialog(
            title = stringResource(Res.string.notification_group_order_title),
            options = listOf(
                NotificationGroupOrder.MOST_URGENT_MEMBER to Res.string.notification_group_order_urgent,
                NotificationGroupOrder.GROUP_ROOT to Res.string.notification_group_order_root,
            ),
            selected = settings.notificationGroupOrder,
            onSelect = { viewModel.updateNotificationGroupOrder(it) },
            onDismiss = { viewModel.dismissOrderingDialog() },
        )
        null -> Unit
    }

    if (viewModel.showSeparatorDialog) {
        VoiceSeparatorDialog(
            initial = settings.notificationVoiceSeparator,
            onSave = { viewModel.updateNotificationVoiceSeparator(it) },
            onDismiss = { viewModel.dismissSeparatorDialog() },
        )
    }

    if (viewModel.showSnoozeDialog) {
        SnoozeTimeDialog(
            selected = settings.swipeToSnoozeMinutes,
            onSelect = { viewModel.setSnoozeTime(it) },
            onDismiss = { viewModel.dismissSnoozeDialog() },
        )
    }

    viewModel.timePickerTarget?.let { target ->
        key(target) {
            val initial = viewModel.timePickerInitialValue(target)
            TimePickerDialog(
                state = rememberTimePickerState(
                    initialHour = initial / (60 * 60_000),
                    initialMinute = (initial / 60_000) % 60,
                    is24Hour = is24HourFormat,
                ),
                initialDisplayMode = if (viewModel.timePickerInputMode) {
                    DisplayMode.Input
                } else {
                    DisplayMode.Picker
                },
                setDisplayMode = { viewModel.updateTimePickerInputMode(it == DisplayMode.Input) },
                selected = { viewModel.setTime(target, it) },
                dismiss = { viewModel.dismissTimePicker() },
            )
        }
    }
}
