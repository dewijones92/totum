package com.dewijones92.totum.reminders.kit

import android.content.Context
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.dewijones92.totum.common.Diag
import java.util.Locale

internal class AndroidSpeechEngine(
    private val context: Context,
    private val tag: String,
    private val attributes: AudioAttributes,
    onReady: (ready: Boolean) -> Unit,
) : SpeechEngine {
    private val tts = TextToSpeech(context) { status -> onReady(status == TextToSpeech.SUCCESS) }

    override fun utter(text: String, volume: Float, onDone: () -> Unit): Boolean {
        tts.setAudioAttributes(attributes)
        tts.language = Locale.UK
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) = context.mainExecutor.execute(onDone)

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                Diag.warn(tag, "dewidebug voice text-to-speech failed for \"$text\"")
                context.mainExecutor.execute(onDone)
            }
        })
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume) }
        return tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, "alarm-${System.nanoTime()}") == TextToSpeech.SUCCESS
    }

    override fun stop() {
        tts.stop()
    }

    override fun shutdown() = tts.shutdown()
}
