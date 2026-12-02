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
 * notification audio stream; the engine is initialised lazily and shut down
 * once the utterance queue drains, so a reminder burst holds no long-lived
 * TTS binding.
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
     * Speak [texts] in order, returning once the queue drains or [timeoutMillis]
     * elapses (receiver goAsync windows are ~10s, so callers can bound the block).
     */
    fun speakBlocking(texts: List<String>, timeoutMillis: Long = 30_000L) {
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
}
