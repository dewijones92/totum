package com.dewijones92.totum.kids

import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

interface KidsMusic {
    fun play(tune: Tune)
    fun under(words: Boolean)
    fun stop()
}

object NoKidsMusic : KidsMusic {
    override fun play(tune: Tune) = Unit
    override fun under(words: Boolean) = Unit
    override fun stop() = Unit
}

class KidsMusicMadeHere(
    private val scope: CoroutineScope,
    private val makes: CoroutineDispatcher = Dispatchers.Default,
    private val players: () -> MediaPlayer = ::MediaPlayer,
) : KidsMusic {
    private val made = mutableMapOf<Tune, ByteArray>()
    private var now: Tune? = null
    private var player: MediaPlayer? = null
    private var coming: Job? = null
    private var underWords = false

    override fun play(tune: Tune) {
        if (tune == now) return
        stop()
        now = tune
        coming = scope.launch {
            val wav = made[tune] ?: withContext(makes) { tune.wav() }.also { made[tune] = it }
            player = begun(wav, tune)
            if (player == null) now = null
        }
    }

    override fun under(words: Boolean) {
        underWords = words
        player?.loud()
    }

    override fun stop() {
        coming?.cancel()
        coming = null
        now = null
        player?.release()
        player = null
    }

    private fun MediaPlayer.loud() = (if (underWords) UNDER_THE_WORDS else 1f).let { setVolume(it, it) }

    private fun begun(wav: ByteArray, tune: Tune): MediaPlayer? {
        val begins = players()
        return runCatching {
            begins.apply {
                setAudioAttributes(MUSIC)
                setDataSource(HeldSound(wav))
                isLooping = true
                loud()
                prepare()
                start()
            }
        }.onSuccess { Diag.log(KidsCorner.TAG, "the tune ${tune.name.lowercase()} plays softly") }
            .onFailure {
                begins.release()
                Diag.warn(KidsCorner.TAG, "could not play the tune ${tune.name.lowercase()}", it)
            }
            .getOrNull()
    }

    private companion object {
        const val UNDER_THE_WORDS = 0.35f
        val MUSIC: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }
}

internal class HeldSound(private val sound: ByteArray) : MediaDataSource() {
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        val count = minOf(size.toLong(), sound.size - position).toInt()
        if (count <= 0) return if (size == 0) 0 else -1
        sound.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
        return count
    }

    override fun getSize(): Long = sound.size.toLong()

    override fun close() = Unit
}
