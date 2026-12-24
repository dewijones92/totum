package com.dewijones92.totum.reminders.kit

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.annotation.RawRes
import com.dewijones92.totum.common.Diag

sealed interface Utterance {
    data class Clip(@param:RawRes val resId: Int, val name: String) : Utterance

    data class Speech(val text: String) : Utterance
}

class AlarmVoice(private val context: Context, private val tag: String) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val queue = ArrayDeque<Pair<Utterance, Float>>()
    private var player: MediaPlayer? = null
    private var focus: AudioFocusRequest? = null
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val speech = AlarmSpeech(tag) { onReady -> AndroidSpeechEngine(context, tag, attributes, onReady) }

    val busy: Boolean get() = player != null || speech.speaking

    fun say(utterance: Utterance, volumePercent: Int = FULL) {
        queue.addLast(utterance to volumePercent / PERCENT)
        Diag.log(tag, "dewidebug voice queued $utterance volume=$volumePercent% queue=${queue.size} busy=$busy")
        if (!busy) next()
    }

    fun stop() {
        queue.clear()
        player?.release()
        player = null
        speech.stop()
        release()
    }

    fun shutdown() {
        stop()
        speech.shutdown()
    }

    private fun next() {
        val (utterance, volume) = queue.removeFirstOrNull() ?: return release()
        if (focus == null) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attributes)
                .build()
            Diag.log(tag, "dewidebug voice focus=${audio.requestAudioFocus(request)}")
            focus = request
        }
        when (utterance) {
            is Utterance.Clip -> playClip(utterance.resId, utterance.name, volume)
            is Utterance.Speech -> speech.speak(utterance.text, volume, ::done)
        }
    }

    private fun playClip(@RawRes clip: Int, name: String, volume: Float) {
        val started = runCatching {
            val afd = context.resources.openRawResourceFd(clip)
            MediaPlayer().apply {
                setAudioAttributes(attributes)
                afd.use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                setVolume(volume, volume)
                setOnCompletionListener { done() }
                setOnErrorListener { _, what, extra ->
                    Diag.warn(tag, "dewidebug voice error what=$what extra=$extra")
                    done()
                    true
                }
                prepare()
                start()
            }
        }.onFailure { Diag.warn(tag, "dewidebug voice could not play clip $name", it) }.getOrNull()
        player = started
        if (started == null) next()
    }

    private fun done() {
        player?.release()
        player = null
        next()
    }

    private fun release() {
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }

    private companion object {
        const val PERCENT = 100f
        const val FULL = 100
    }
}
