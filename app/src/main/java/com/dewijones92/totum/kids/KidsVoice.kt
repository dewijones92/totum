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
    override val speaking: StateFlow<Boolean> = MutableStateFlow(false)

    override fun say(clips: List<Clip>) {
        said += clips
    }

    override fun stop() = Unit
}

class AssetKidsVoice(context: Context) : KidsVoice {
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

    private fun play(clip: Clip): MediaPlayer? {
        val made = MediaPlayer()
        return runCatching {
            made.apply {
                setAudioAttributes(SPOKEN)
                assets.openFd(clip.asset).use { setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                setOnCompletionListener { next() }
                setOnErrorListener { _, what, extra ->
                    Diag.warn(KidsCorner.TAG, "the clip ${clip.key} stopped: what=$what extra=$extra")
                    next()
                    true
                }
                prepare()
                start()
            }
        }.onFailure {
            made.release()
            Diag.warn(KidsCorner.TAG, "could not play the clip ${clip.key}", it)
        }.getOrNull()
    }

    private companion object {
        val SPOKEN: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }
}
