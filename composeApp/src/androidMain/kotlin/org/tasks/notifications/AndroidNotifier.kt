package org.tasks.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import co.touchlab.kermit.Logger
import com.todoroo.astrid.alarms.AlarmService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.tasks.MainActivity
import org.tasks.data.dao.NotificationDao
import org.tasks.data.dao.TaskDao
import org.tasks.data.entity.Alarm
import org.tasks.data.entity.Notification
import org.tasks.data.entity.Task
import org.tasks.preferences.TasksPreferences
import org.tasks.preferences.applyTtsSubstitutions
import org.tasks.preferences.decodeTtsSubstitutions
import org.tasks.service.UpgradeState
import org.tasks.time.DateTimeUtils2.currentTimeMillis

private const val TAG = "AndroidNotifier"

/**
 * Real Android reminder delivery for the composeApp build, replacing the no-op
 * stub that shipped while the port was unfinished.
 *
 * The engine (AlarmService: alarm rows from due date + reminder time + recurrence,
 * quiet-hours adjustment, snooze) is shared KMP code and already maintained by the
 * shared TaskEditViewModel on every save. This class is the Android runtime that
 * consumes it: a notification channel pair, one exact AlarmManager alarm pointing at
 * the next alarm time, and the present/cancel plumbing onto NotificationManagerCompat.
 *
 * Alarm times are `task id`-keyed notification ids, matching the legacy app, so
 * cancelling by task id is exact. Every entry point is idempotent and safe to call
 * from a BroadcastReceiver with goAsync() (see Receivers.kt).
 */
class AndroidNotifier(
    private val context: Context,
    private val scope: CoroutineScope,
    private val upgradeState: UpgradeState,
    private val alarmService: () -> AlarmService,
    private val notificationDao: NotificationDao,
    private val taskDao: TaskDao,
    private val tasksPreferences: TasksPreferences,
    private val voiceOutputAssistant: VoiceOutputAssistant,
) : Notifier {

    private val notificationManager: NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val alarmManager: AlarmManager =
        context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    // ---- lifecycle -------------------------------------------------------

    /**
     * Create channels (idempotent) and run a trigger-and-reschedule pass.
     * [voiceBudgetMs] bounds how long the caller waits for queued voice
     * announcements to drain: receiver goAsync windows must stay ~8s, while the
     * app process can afford the whole backlog (app-open overdue burst).
     */
    suspend fun kick(caller: String, voiceBudgetMs: Long = RECEIVER_VOICE_BUDGET_MS) {
        createChannels()
        upgradeState.awaitReady("AndroidNotifier kick ($caller)")
        triggerPass()
        // awaitIdle blocks its thread; callers may be on Dispatchers.Main.
        withContext(Dispatchers.IO) { voiceOutputAssistant.awaitIdle(voiceBudgetMs) }
    }

    fun createChannels() {
        notificationManager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_REMINDERS,
                "Reminders",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Task due-date and reminder-time notifications"
            },
        )
        notificationManager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MISCELLANEOUS,
                "Other",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Silent ongoing notifications"
            },
        )
    }

    // ---- Notifier --------------------------------------------------------

    override suspend fun cancel(id: Long, reason: CancelReason) =
        cancel(listOf(id), reason)

    override suspend fun cancel(ids: List<Long>, reason: CancelReason) {
        Logger.d(tag = TAG) { "Cancelling notifications for $ids reason=$reason" }
        val manager = NotificationManagerCompat.from(context)
        ids.forEach { manager.cancel(it.toInt()) }
        notificationDao.deleteAll(ids)
    }

    override suspend fun cancelAll(reason: CancelReason) {
        cancel(notificationDao.getAll(), reason)
    }

    /**
     * A task changed (TaskSaver calls this after every save): run a pass now —
     * AlarmService.triggerAlarms returns the *next* alarm time as a side effect,
     * so this both delivers anything due and re-arms the alarm for the new state.
     */
    override fun triggerNotifications() {
        scope.launch { triggerPass() }
    }

    override suspend fun updateTimerNotification() {
        // Timers are a legacy-app feature; not ported (SPEC v3).
    }

    // ---- alarm plumbing --------------------------------------------------

    /**
     * Deliver everything due and re-arm the AlarmManager for the next alarm.
     * Runs the same path the alarm receiver uses, so startup/boot/save all share
     * one implementation.
     */
    suspend fun triggerPass() {
        createChannels()
        if (!tasksPreferences.get(TasksPreferences.notificationsEnabled, true)) {
            // Master switch off: stand down the alarm entirely, and clear any
            // notifications already posted (otherwise persistent rows would
            // linger in the shade with no engine left to retire them).
            scheduleAlarm(0L)
            cancelAll(CancelReason.DISABLED)
            return
        }
        reconcileStaleNotifications()
        val next = alarmService().triggerAlarms { due -> present(due) }
        scheduleAlarm(next)
    }

    /**
     * Cancel OS notifications whose task no longer owns an active alarm row.
     *
     * Posting is level-triggered while the alarm row exists, but turning a
     * reminder off (or clearing its due time) only deletes the alarm row — the
     * already-posted notification would otherwise live forever, and with
     * "persistent notifications" on it cannot even be swiped away. Every pass
     * (app open, task save, alarm fire, boot) reconciles the queue against the
     * alarm table so a disabled reminder clears within one pass.
     */
    private suspend fun reconcileStaleNotifications() {
        val queued = notificationDao.getAll()
        if (queued.isEmpty()) {
            return
        }
        val active = alarmService().taskIdsWithActiveAlarms()
        val stale = queued.filterNot(active::contains)
        if (stale.isEmpty()) {
            return
        }
        Logger.d(tag = TAG) { "Reconcile: cancelling stale notifications for $stale" }
        cancel(stale, CancelReason.STALE)
    }

    /**
     * Queue rows + post OS notifications for the due batch; returns handled task ids.
     *
     * Both the shade stack and the voice queue follow the configured ordering
     * (SPEC-voice-ordering.md): NotificationOrdering sorts the burst — overdue or
     * priority axis, optional drill-down blocks by top-level ancestor, snooze
     * urgency — and posting order is presentation order. Blocks whose context root
     * is not itself due contribute a voice-only header utterance (never a
     * notification row).
     */
    private suspend fun present(due: List<Notification>): Collection<Long> {
        val manager = NotificationManagerCompat.from(context)
        val handled = mutableListOf<Long>()
        val spokenTitles = mutableListOf<String>()
        if (due.isEmpty()) {
            return handled
        }
        notificationDao.insertAll(due)
        val dueByTask = LinkedHashMap<Long, Pair<Notification, Task>>()
        due.forEach { entry ->
            val task = taskDao.fetch(entry.taskId)
            if (task == null || task.isCompleted || task.isDeleted) {
                notificationDao.delete(entry.taskId)
            } else {
                dueByTask[entry.taskId] = entry to task
            }
        }
        val orderingPrefs = OrderingPreferences(
            order = tasksPreferences.get(TasksPreferences.notificationOrder, NotificationOrder.OVERDUE_FIRST),
            grouping = tasksPreferences.get(TasksPreferences.notificationGrouping, NotificationGrouping.DRILL_DOWN),
            groupOrder = tasksPreferences.get(TasksPreferences.notificationGroupOrder, NotificationGroupOrder.MOST_URGENT_MEMBER),
            snoozeUrgency = tasksPreferences.get(TasksPreferences.notificationSnoozeUrgency, true),
            separator = tasksPreferences.get(
                TasksPreferences.notificationVoiceSeparator,
                DEFAULT_VOICE_SEPARATOR
            ),
        )
        val orderingEntries = dueByTask.values.map { (entry, task) ->
            val root = task.treeRoot()
            OrderingEntry(
                taskId = task.id,
                rootId = root.rootId,
                depth = root.depth,
                rootTitle = root.title,
                priority = task.priority,
                dueDate = task.dueDate,
                snoozed = entry.type == Alarm.TYPE_SNOOZE,
                alarmTime = entry.timestamp,
            )
        }
        val ordered = NotificationOrdering(orderingPrefs).order(orderingEntries)
        val persistent = tasksPreferences.get(TasksPreferences.persistentNotifications, true)
        ordered.forEach { slot ->
            val pair = dueByTask[slot.taskId] ?: return@forEach
            val (entry, task) = pair
            val title = task.title
            val contentIntent = PendingIntent.getActivity(
                context,
                entry.taskId.toInt(),
                Intent(context, MainActivity::class.java)
                    .putExtra(EXTRA_TASK_ID, entry.taskId)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val builder = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setSmallIcon(org.tasks.R.drawable.ic_notification_reminder)
                .setContentTitle(title)
                .setContentText(task.notes.orEmpty().ifBlank { null })
                .setWhen(entry.timestamp)
                .setShowWhen(true)
                .setTicker(title)
                // Honour the shared "Persistent notifications" preference:
                // ongoing = stays in the shade until dismissed or the task is
                // completed/deleted (TaskSaver cancels through Notifier.cancel);
                // non-ongoing = plain notification that auto-clears on tap.
                .setOngoing(persistent)
                .setAutoCancel(!persistent)
                .setOnlyAlertOnce(false)
                .setContentIntent(contentIntent)
            try {
                manager.notify(entry.taskId.toInt(), builder.build())
                handled += entry.taskId
                slot.separator?.takeIf { it.isNotBlank() }?.let { spokenTitles += it }
                slot.header?.takeIf { it.isNotBlank() }?.let { spokenTitles += it }
                spokenTitles += title.orEmpty()
            } catch (e: SecurityException) {
                // POST_NOTIFICATIONS revoked: keep the queue, drop the presentation.
                Logger.w(tag = TAG) { "Notification permission revoked; not presenting ${entry.taskId}" }
            }
        }
        if (spokenTitles.isNotEmpty() &&
                tasksPreferences.get(TasksPreferences.voiceReminders, false) &&
                !voiceOutputAssistant.notificationsMuted()
        ) {
            // Legacy parity (Notifier.triggerNotifications): read the titles aloud
            // on the notification stream, after user-defined substitutions (speech
            // engines expand "A/" to "area"; the substitutions list mutes that).
            // Fire-and-forget onto the serialising voice queue — kick()/awaitIdle
            // decides how long the caller stays alive to hear them. The legacy
            // call-state gate is omitted intentionally (READ_PHONE_STATE avoidance).
            val substitutions = decodeTtsSubstitutions(
                tasksPreferences.get(TasksPreferences.ttsSubstitutions, ""),
            )
            // User ceiling ("max voice duration", 5s..3min, default 15s): bounds
            // the batch watchdog, and how long the hold service keeps the process
            // alive past the receiver's goAsync window so long bursts are not
            // truncated mid-sentence.
            val maxDurationMs = 1_000L * tasksPreferences.get(
                TasksPreferences.voiceMaxDurationSeconds,
                org.tasks.preferences.DEFAULT_VOICE_MAX_DURATION_SECONDS,
            ).coerceIn(5, 180)
            val titles = spokenTitles.map { applyTtsSubstitutions(it, substitutions) }
            // Clock/date preamble leads every batch ("It's 5:45 PM on the third
            // of January"); voice-only, never a notification row.
            val announcedTitles = if (tasksPreferences.get(
                    TasksPreferences.voiceAnnounceTimeDate,
                    true,
                )
            ) {
                listOf(
                    VoiceAnnouncement.clockPrefix(
                        org.tasks.time.DateTimeUtils2.currentTimeMillis(),
                        android.text.format.DateFormat.is24HourFormat(context),
                    ),
                ) + titles
            } else {
                titles
            }
            voiceOutputAssistant.enqueue(
                announcedTitles,
                maxDurationMs,
            )
            VoiceHoldService.start(context, maxDurationMs)
        }
        return handled
    }

    /**
     * Walk the parent chain to the top-level ancestor: block key, tree depth, and
     * the root's title (used as the voice header only when the root is not itself
     * due — a project usually has no alarm of its own). Deleted ancestors collapse
     * to the highest reachable one; the visited set makes corrupt cycles terminate.
     */
    private suspend fun Task.treeRoot(): TreeRoot {
        if (parent == 0L) return TreeRoot(id, 0, null)
        var current = this
        var depth = 0
        val visited = hashSetOf(id)
        while (current.parent != 0L) {
            val parentTask = taskDao.fetch(current.parent) ?: break
            if (!visited.add(parentTask.id)) break
            depth++
            current = parentTask
        }
        return if (current.id == id) {
            TreeRoot(id, 0, null)
        } else {
            TreeRoot(current.id, depth, current.title)
        }
    }

    private data class TreeRoot(val rootId: Long, val depth: Int, val title: String?)

    private fun scheduleAlarm(next: Long) {
        val intent = Intent(context, ReminderReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context,
            ALARM_REQUEST_CODE,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (next <= 0L) {
            alarmManager.cancel(pending)
            return
        }
        val time = maxOf(next, currentTimeMillis())
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                alarmManager.canScheduleExactAlarms()
        if (exact) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, pending)
        } else {
            // No exact-alarm permission: best-effort window alarm (SPEC D4).
            alarmManager.setWindow(AlarmManager.RTC_WAKEUP, time, 10 * 60_000L, pending)
        }
    }

    companion object {
        const val CHANNEL_REMINDERS = "notifications"
        const val CHANNEL_MISCELLANEOUS = "notifications_miscellaneous"
        const val EXTRA_TASK_ID = "task_id"
        private const val ALARM_REQUEST_CODE = 91
        /** goAsync windows are ~10s; leave room for DB + presentation work. */
        const val RECEIVER_VOICE_BUDGET_MS = 8_000L
        /** App-open burst: enough for a long overdue backlog to be read in full. */
        const val APP_VOICE_BUDGET_MS = 180_000L
    }
}
