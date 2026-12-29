package com.dewijones92.totum.kids

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

interface KidsVoice {
    val saying: StateFlow<Clip?>
    val sounding: StateFlow<Boolean>
    fun say(clips: List<Clip>, after: ShortArray? = null)
    fun squeak(sound: ShortArray)
    fun stop()
}

suspend fun KidsVoice.settles(atLeastMs: Long = 0) {
    delay(atLeastMs)
    if (!sounding.value) return
    withTimeoutOrNull(LONGEST_WAIT_MS) { comesToRest() }
        ?: Diag.log(KidsCorner.TAG, "the voice is still not done after $LONGEST_WAIT_MS ms; the game goes on")
}

private suspend fun KidsVoice.comesToRest() {
    do {
        sounding.first { !it }
        delay(A_BREATH_MS)
    } while (sounding.value)
}

internal const val LONGEST_WAIT_MS = 10_000L
internal const val A_BREATH_MS = 300L

class SilentKidsVoice : KidsVoice {
    val said = mutableListOf<List<Clip>>()
    val before = mutableListOf<ShortArray>()
    var squeaks = 0
        private set
    var stops = 0
        private set
    override val saying = MutableStateFlow<Clip?>(null)
    override val sounding = MutableStateFlow(false)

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
    private val said = MutableStateFlow<Clip?>(null)
    private val plays = MutableStateFlow(false)
    override val saying: StateFlow<Clip?> = said.asStateFlow()
    override val sounding: StateFlow<Boolean> = plays.asStateFlow()

    override fun say(clips: List<Clip>, after: ShortArray?) {
        if (clips.isEmpty() && after == null) return
        silence()
        waiting += clips
        player = after?.let(::made)
        if (player == null) next()
        plays.value = player != null
    }

    override fun squeak(sound: ShortArray) {
        if (player == null) player = made(sound)
        plays.value = player != null
    }

    private fun made(sound: ShortArray): MediaPlayer? {
        val wav = OwnTake.asWav(sound)
        return started("a sound made in code") { setDataSource(HeldSound(wav)) }
            .onFailure { Diag.warn(KidsCorner.TAG, "could not play a sound made in code", it) }
            .getOrNull()
    }

    override fun stop() {
        silence()
        plays.value = false
    }

    private fun silence() {
        waiting.clear()
        player?.release()
        player = null
        said.value = null
    }

    private fun next() {
        player?.release()
        player = null
        do {
            val clip = waiting.removeFirstOrNull()
            said.value = clip
            player = clip?.let(::play)
        } while (clip != null && player == null)
        plays.value = player != null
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
