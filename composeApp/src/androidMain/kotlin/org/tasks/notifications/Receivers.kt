package org.tasks.notifications

import android.content.BroadcastReceiver
import android.content.BroadcastReceiver.PendingResult
import android.content.Context
import android.content.Intent
import co.touchlab.kermit.Logger
import kotlinx.coroutines.runBlocking
import org.koin.core.context.GlobalContext.get

private const val TAG = "NotificationReceivers"

/** Fired by the AlarmManager armed in AndroidNotifier.scheduleAlarm. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runKick("alarm", goAsync())
    }
}

/**
 * Re-arm after anything that wipes pending alarms: reboot, app update, wall-clock
 * or timezone change (alarm times are absolute, but overdue catch-up and quiet-hours
 * math depend on the clock).
 */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            -> {
                // Both wipe the FGS; re-host the MCP listener if the user left it
                // on (SPEC-phone-mcp D4). BOOT_COMPLETED receivers are FGS-exempt.
                org.tasks.mcp.McpServerService.startIfEnabled(context)
                runKick(intent.action ?: "system", goAsync())
            }

            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            -> runKick(intent.action ?: "system", goAsync())

            else -> Unit
        }
    }
}

/**
 * Receiver bodies must return promptly; goAsync() keeps the process alive while the
 * work runs on a background thread. runBlocking on that thread (not the Koin app
 * scope) so finish() strictly follows completion. kick() awaits DB migrations via
 * UpgradeState before touching the alarm service.
 */
private fun runKick(caller: String, pending: PendingResult) {
    Thread {
        try {
            runBlocking {
                get().get<AndroidNotifier>().kick(caller)
            }
        } catch (e: Exception) {
            Logger.e(tag = TAG) { "Notification kick failed ($caller): ${e.message}" }
        } finally {
            pending.finish()
        }
    }.apply {
        isDaemon = true
        start()
    }
}
