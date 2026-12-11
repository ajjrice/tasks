package org.tasks.mcp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import co.touchlab.kermit.Logger
import kotlinx.coroutines.runBlocking
import org.koin.core.context.GlobalContext.get
import org.tasks.preferences.TasksPreferences
import org.tasks.service.UpgradeState

/**
 * Always-listening host for the MCP server (SPEC-phone-mcp D2/D4). The socket
 * itself is owned by [AndroidMcpServerController] (Koin singleton, shared with
 * the settings UI); this service contributes the `specialUse` foreground state
 * that keeps the process warm through Doze and the START_STICKY + boot-receiver
 * crash resilience. The persistent notification is deliberately honest: it
 * states the port the agent can reach.
 */
class McpServerService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(port = null),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        Thread {
            try {
                val koin = get()
                // The boot receiver can beat DB migrations; the server must not
                // answer tool calls against an unmigrated schema.
                runBlocking { koin.get<UpgradeState>().awaitReady("McpServerService") }
                val controller = koin.get<AndroidMcpServerController>()
                runBlocking { controller.initialize() }
                if (!controller.state.value.enabled) {
                    // Toggle off (or disabled prefs restored from a backup):
                    // nothing to host — retire the FGS.
                    stopSelf()
                    return@Thread
                }
                getSystemService(NotificationManager::class.java)
                    ?.notify(NOTIFICATION_ID, buildNotification(controller.state.value.port))
            } catch (e: Exception) {
                Logger.w(tag = TAG) { "MCP server service start failed: ${e.message}" }
                stopSelf()
            }
        }.apply {
            isDaemon = true
            start()
        }
        return START_STICKY
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "MCP server",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Persistent notice while the MCP server listens for agent connections"
                setShowBadge(false)
            },
        )
    }

    private fun buildNotification(port: Int?): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(org.tasks.R.drawable.ic_notification_reminder)
            .setContentTitle("MCP server")
            .setContentText(
                if (port != null) "Listening on :$port" else "Starting…",
            )
            .setOngoing(true)
            .setSilent(true)
            .build()

    companion object {
        private const val TAG = "McpServerService"
        private const val NOTIFICATION_ID = 9102
        private const val CHANNEL_ID = "mcp_server"

        /** Start from the settings toggle or the boot receiver (FGS-exempt). */
        fun start(context: Context) {
            try {
                context.startForegroundService(
                    Intent(context, McpServerService::class.java),
                )
            } catch (e: Exception) {
                // Background-start restriction (e.g. boot raced with lockstate):
                // the controller still serves while the process lives; the next
                // app open or boot retry re-holds it.
                Logger.w(tag = TAG) { "start failed: ${e.message}" }
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, McpServerService::class.java))
        }

        /** Boot receiver entry point: only wake the FGS when the user left it on. */
        fun startIfEnabled(context: Context) {
            // Off the main thread: the suspend read awaits the DataStore snapshot
            // (the synchronous view can still be empty right after boot).
            Thread {
                try {
                    val enabled = runBlocking {
                        get().get<TasksPreferences>()
                            .get(TasksPreferences.mcpServerEnabled, false)
                    }
                    if (enabled) start(context)
                } catch (e: Exception) {
                    Logger.w(tag = TAG) { "enabled check failed: ${e.message}" }
                }
            }.apply {
                isDaemon = true
                start()
            }
        }
    }
}
