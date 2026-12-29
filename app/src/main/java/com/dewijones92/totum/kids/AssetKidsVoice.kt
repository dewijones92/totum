package com.dewijones92.totum.kids

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AssetKidsVoice(context: Context, private val own: OwnSounds = NoOwnSounds) : KidsVoice {
    private val assets = context.applicationContext.assets
    private val said = MutableStateFlow<Clip?>(null)
    private val plays = MutableStateFlow(false)
    override val saying: StateFlow<Clip?> = said.asStateFlow()
    override val sounding: StateFlow<Boolean> = plays.asStateFlow()
    private val turns = SoundsInTurn(::play, ::made, MediaPlayer::release, said, plays)

    override fun say(clips: List<Clip>, after: ShortArray?) = turns.say(clips, after)

    override fun squeak(sound: ShortArray) = turns.squeak(sound)

    override fun stop() = turns.stop()

    private fun made(sound: ShortArray): MediaPlayer? {
        val wav = OwnTake.asWav(sound)
        return started("a sound made in code") { setDataSource(HeldSound(wav)) }
            .onFailure { Diag.warn(KidsCorner.TAG, "could not play a sound made in code", it) }
            .getOrNull()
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
                setOnCompletionListener(turns::over)
                setOnErrorListener { stopped, error, extra ->
                    Diag.warn(KidsCorner.TAG, "$what stopped: what=$error extra=$extra")
                    turns.over(stopped)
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
