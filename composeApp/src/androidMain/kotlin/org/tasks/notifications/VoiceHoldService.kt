package org.tasks.notifications

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import co.touchlab.kermit.Logger
import org.koin.core.context.GlobalContext.get

private const val TAG = "VoiceHoldService"

/**
 * Keeps the app process alive while queued voice reminders are still playing.
 *
 * The alarm route runs through a BroadcastReceiver whose goAsync window the OS
 * caps around 10 s — past that the receiver finishes and the process may be
 * frozen mid-sentence (the truncation the 8 s RECEIVER_VOICE_BUDGET_MS caused
 * for long bursts). The TTS batch itself runs on VoiceOutputAssistant's serial
 * queue in this process, so what the queue needs is a process that stays
 * non-cached until it drains. This service holds a silent foreground
 * notification for up to [EXTRA_DURATION_MS] (the user's "max voice duration"
 * preference) and stops itself once the voice queue is idle.
 *
 * Background-start legality: the service is only launched from an exact-alarm
 * receiver, the BOOT_COMPLETED receiver, or while the app is already visible —
 * all exempt from the Android 12+ background FGS restrictions.
 */
class VoiceHoldService : Service() {

    private val binder = Binder()

    /** Bumped per start so a superseded hold thread stops racing the new one. */
    @Volatile
    private var generation = 0

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val durationMs = intent?.getLongExtra(EXTRA_DURATION_MS, DEFAULT_HOLD_MS) ?: DEFAULT_HOLD_MS
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(),
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
        val myGeneration = ++generation
        Thread {
            val assistant = try {
                get().get<VoiceOutputAssistant>()
            } catch (e: Exception) {
                null
            }
            try {
                assistant?.awaitIdle(durationMs)
            } catch (e: Exception) {
                Logger.w(tag = TAG) { "voice hold wait failed: ${e.message}" }
            }
            // Only the newest start may retire the service; a newer kick re-holds.
            if (generation == myGeneration) {
                try {
                    stopSelf()
                } catch (e: Exception) {
                    // service already stopping
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, AndroidNotifier.CHANNEL_MISCELLANEOUS)
            .setSmallIcon(org.tasks.R.drawable.ic_notification_reminder)
            .setContentTitle("Reading reminders")
            .setOngoing(true)
            .setSilent(true)
            .build()

    companion object {
        const val EXTRA_DURATION_MS = "voice_hold_duration_ms"
        private const val NOTIFICATION_ID = 9101
        private const val DEFAULT_HOLD_MS = 15_000L

        /** Hold the process for up to [durationMs] while the voice queue drains. */
        fun start(context: Context, durationMs: Long) {
            val intent = Intent(context, VoiceHoldService::class.java)
                .putExtra(EXTRA_DURATION_MS, durationMs)
            try {
                context.startForegroundService(intent)
            } catch (e: Exception) {
                // Foreground-start restrictions or service busy: speech still
                // plays as far as the process lives — never fail the trigger pass.
                Logger.w(tag = TAG) { "voice hold start failed: ${e.message}" }
            }
        }
    }
}
