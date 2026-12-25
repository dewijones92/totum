package com.dewijones92.totum.kids

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface KidsVoice {
    val speaking: StateFlow<Boolean>
    fun say(clips: List<Clip>)
    fun stop()
}

class SilentKidsVoice : KidsVoice {
    val said = mutableListOf<List<Clip>>()
    var stops = 0
        private set
    override val speaking: StateFlow<Boolean> = MutableStateFlow(false)

    override fun say(clips: List<Clip>) {
        said += clips
    }

    override fun stop() {
        stops++
    }
}

class AssetKidsVoice(context: Context, private val own: OwnSounds = NoOwnSounds) : KidsVoice {
    private val assets = context.applicationContext.assets
    private val waiting = ArrayDeque<Clip>()
    private var player: MediaPlayer? = null
    private val sounding = MutableStateFlow(false)
    override val speaking: StateFlow<Boolean> = sounding.asStateFlow()

    override fun say(clips: List<Clip>) {
        if (clips.isEmpty()) return
        stop()
        waiting += clips
        next()
    }

    override fun stop() {
        waiting.clear()
        player?.release()
        player = null
        sounding.value = false
    }

    private fun next() {
        player?.release()
        player = null
        while (player == null) {
            val clip = waiting.removeFirstOrNull()
            if (clip == null) {
                sounding.value = false
                return
            }
            player = play(clip)
        }
        sounding.value = true
    }

    private fun play(clip: Clip): MediaPlayer? = recorded(clip) ?: fromTheApp(clip)

    private fun recorded(clip: Clip): MediaPlayer? {
        val file = own.soundOf(clip) ?: return null
        return started("a recording") { file.inputStream().use { setDataSource(it.fd) } }
            .onFailure { Diag.warn(KidsCorner.TAG, "could not play a recording: ${it.javaClass.simpleName}") }
            .getOrNull()
    }

    private fun fromTheApp(clip: Clip): MediaPlayer? {
        if (clip !in Clips.all) return null
        return started("the clip ${clip.key}") {
            assets.openFd(clip.asset).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
        }.onFailure { Diag.warn(KidsCorner.TAG, "could not play the clip ${clip.key}", it) }.getOrNull()
    }

    private fun started(what: String, open: MediaPlayer.() -> Unit): Result<MediaPlayer> {
        val made = MediaPlayer()
        return runCatching {
            made.apply {
                setAudioAttributes(SPOKEN)
                open()
                setOnCompletionListener { next() }
                setOnErrorListener { _, error, extra ->
                    Diag.warn(KidsCorner.TAG, "$what stopped: what=$error extra=$extra")
                    next()
                    true
                }
                prepare()
                start()
            }
        }.onFailure { made.release() }
    }

    companion object {
        val SPOKEN: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }
}
