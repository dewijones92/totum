package com.dewijones92.totum.kids

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface KidsVoice {
    val saying: StateFlow<Clip?>
    fun say(clips: List<Clip>, after: ShortArray? = null)
    fun squeak(sound: ShortArray)
    fun stop()
}

class SilentKidsVoice : KidsVoice {
    val said = mutableListOf<List<Clip>>()
    val before = mutableListOf<ShortArray>()
    var squeaks = 0
        private set
    var stops = 0
        private set
    override val saying = MutableStateFlow<Clip?>(null)

    override fun say(clips: List<Clip>, after: ShortArray?) {
        said += clips
        if (after != null) before += after
    }

    override fun squeak(sound: ShortArray) {
        squeaks++
    }

    override fun stop() {
        stops++
    }
}

class AssetKidsVoice(context: Context, private val own: OwnSounds = NoOwnSounds) : KidsVoice {
    private val assets = context.applicationContext.assets
    private val waiting = ArrayDeque<Clip>()
    private var player: MediaPlayer? = null
    private val sounding = MutableStateFlow<Clip?>(null)
    override val saying: StateFlow<Clip?> = sounding.asStateFlow()

    override fun say(clips: List<Clip>, after: ShortArray?) {
        if (clips.isEmpty()) return
        stop()
        waiting += clips
        player = after?.let(::made)
        if (player == null) next()
    }

    override fun squeak(sound: ShortArray) {
        if (sounding.value != null || waiting.isNotEmpty()) return
        player?.release()
        player = made(sound)
    }

    private fun made(sound: ShortArray): MediaPlayer? {
        val wav = OwnTake.asWav(sound)
        return started("a sound made in code") { setDataSource(Held(wav)) }
            .onFailure { Diag.warn(KidsCorner.TAG, "could not play a sound made in code", it) }
            .getOrNull()
    }

    override fun stop() {
        waiting.clear()
        player?.release()
        player = null
        sounding.value = null
    }

    private fun next() {
        player?.release()
        player = null
        while (player == null) {
            val clip = waiting.removeFirstOrNull()
            sounding.value = clip
            if (clip == null) return
            player = play(clip)
        }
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

    private class Held(private val sound: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            val count = minOf(size.toLong(), sound.size - position).toInt()
            if (count <= 0) return if (size == 0) 0 else -1
            sound.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            return count
        }

        override fun getSize(): Long = sound.size.toLong()

        override fun close() = Unit
    }

    companion object {
        val SPOKEN: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
    }
}
