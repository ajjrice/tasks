package org.tasks.notifications

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import co.touchlab.kermit.Logger
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "VoiceOutputAssistant"

/**
 * Reads reminder titles aloud via the system TextToSpeech engine, mirroring the
 * legacy com.todoroo.astrid.voice.VoiceOutputAssistant (which used the
 * pre-API-21 HashMap/OnUtteranceCompletedListener API). Spoken on the
 * notification audio stream; one engine per queued batch, torn down once the
 * batch drains.
 *
 * Rate limit: when the app opens, every overdue reminder fires at once. Batches
 * are announced on a single serialising queue ([enqueue]) so concurrent passes
 * (app-open kick, alarm receiver, boot receiver) never flush each other, and the
 * app process drains the whole backlog instead of a fixed budget.
 */
class VoiceOutputAssistant(private val context: Context) {

    private val audioManager: AudioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val notificationManager: NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /** Legacy gate: don't talk over ringer-silent/vibrate devices or alarm-only DND. */
    fun notificationsMuted(): Boolean =
        audioManager.ringerMode != AudioManager.RINGER_MODE_NORMAL ||
                notificationManager.currentInterruptionFilter ==
                NotificationManager.INTERRUPTION_FILTER_NONE

    /**
     * Queue [texts] for announcement on the serialising voice thread; returns
     * immediately. Batches play strictly in submission order, one engine per
     * batch, so overlapping trigger passes cannot cut each other off.
     *
     * [maxDurationMs] is the batch watchdog ceiling (user preference
     * "max voice duration"): a batch that has not drained by then is cut off,
     * matching the legacy behaviour of bounding speech per trigger.
     */
    fun enqueue(texts: List<String>, maxDurationMs: Long) {
        val toSpeak = texts.filter { it.isNotBlank() }
        if (toSpeak.isEmpty()) {
            return
        }
        speechQueue.execute { runBatch(toSpeak, maxDurationMs.coerceAtLeast(1_000L)) }
    }

    /**
     * Block until every queued batch has been announced or [timeoutMillis]
     * elapses. Receiver goAsync windows (~10s) bound this well below the queue
     * drain time; the app-open path passes a budget large enough to cover the
     * whole backlog, keeping the process alive until speech finishes.
     */
    fun awaitIdle(timeoutMillis: Long) {
        // FIFO single-thread executor: a marker task runs only after backlog drain.
        try {
            speechQueue.submit<Unit> { }.get(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (e: Exception) {
            Logger.w(tag = TAG) { "voice drain wait ended: ${e.message}" }
        }
    }

    /** Speak [texts] in order on a fresh engine, returning when it drains or [timeoutMillis] elapses. */
    private fun runBatch(texts: List<String>, timeoutMillis: Long) {
        val toSpeak = texts.filter { it.isNotBlank() }
        if (toSpeak.isEmpty()) {
            return
        }
        val done = CountDownLatch(1)
        val failed = AtomicBoolean(false)
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status != TextToSpeech.SUCCESS || engine == null) {
                failed.set(true)
                done.countDown()
                return@TextToSpeech
            }
            val tts = engine ?: run {
                failed.set(true)
                done.countDown()
                return@TextToSpeech
            }
            try {
                tts.language = Locale.getDefault()
            } catch (e: Exception) {
                Logger.w(tag = TAG) { "TTS locale unavailable: ${e.message}" }
            }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == LAST_ID) {
                        done.countDown()
                    }
                }

                @Deprecated("kept for pre-API-21 engines")
                override fun onError(utteranceId: String?) {
                    failed.set(true)
                    done.countDown()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    failed.set(true)
                    done.countDown()
                }
            })
            val params = Bundle().apply {
                putInt(
                    TextToSpeech.Engine.KEY_PARAM_STREAM,
                    AudioManager.STREAM_NOTIFICATION,
                )
            }
            toSpeak.forEachIndexed { index, text ->
                val id = if (index == toSpeak.lastIndex) LAST_ID else "reminder-$index"
                params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, id)
                tts.speak(text, TextToSpeech.QUEUE_ADD, params, id)
            }
        }
        try {
            done.await(timeoutMillis, TimeUnit.MILLISECONDS)
        } finally {
            if (failed.get()) {
                Logger.w(tag = TAG) { "TTS unavailable; skipped ${toSpeak.size} reminders" }
            }
            try {
                engine?.stop()
            } catch (e: Exception) {
                // engine already torn down
            }
            try {
                // shutdown must run on the thread that created the engine or after init;
                // TextToSpeech.shutdown is documented main-thread, but is safe to call
                // from the creating context once the queue drained.
                engine?.shutdown()
            } catch (e: Exception) {
                Logger.w(tag = TAG) { "TTS shutdown failed: ${e.message}" }
            }
        }
    }

    companion object {
        private const val LAST_ID = "reminder-last"
    }

    private val speechQueue: java.util.concurrent.ExecutorService =
        java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "voice-reminder").apply { isDaemon = true }
        }
}
