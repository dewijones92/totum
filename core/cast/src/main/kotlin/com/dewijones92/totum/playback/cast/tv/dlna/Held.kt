package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFrom
import com.dewijones92.totum.playback.cast.tv.TvPlayerNow

internal data class Held(
    val load: Long,
    val sender: Sender,
    val item: SentItem,
    val step: Step,
    val sinceMs: Long,
    val play: Boolean = false,
    val startAtMs: Long = 0L,
    val overAtMs: Long? = null,
    val shown: Boolean = true,
) {
    enum class Step { ASKING, STOPPED, GIVEN, REFUSED }

    fun isOver(now: TvPlayerNow): Boolean =
        step == Step.GIVEN && now.load == load && (now.ended || now.failure != null)

    fun face(now: TvPlayerNow): TvFace? = when (step) {
        Step.ASKING -> TvFace.Asking(sender)
        Step.STOPPED -> TvFace.Ready(sender.name, from = TvFrom.ANOTHER_APP)
        Step.GIVEN -> playing(now.takeIf { it.load == load } ?: coming())
        Step.REFUSED -> item.trouble?.let { playing(TvPlayerNow(failure = it)) }
    }

    private fun coming() = TvPlayerNow(load, startAtMs, playing = true, buffering = true)

    private fun playing(now: TvPlayerNow) =
        TvFace.Playing(sender.name, item.title, item.by, now, from = TvFrom.ANOTHER_APP)
}

internal enum class Transport {
    NO_MEDIA_PRESENT,
    STOPPED,
    TRANSITIONING,
    PLAYING,
    PAUSED_PLAYBACK,
}

internal data class Standing(
    val transport: Transport,
    val failed: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long? = null,
) {
    val mayDo: String
        get() = when (transport) {
            Transport.NO_MEDIA_PRESENT -> ""
            Transport.STOPPED -> "Play,Seek"
            Transport.TRANSITIONING -> "Stop"
            Transport.PLAYING -> "Pause,Stop,Seek"
            Transport.PAUSED_PLAYBACK -> "Play,Stop,Seek"
        }

    companion object {
        fun of(held: Held?, now: TvPlayerNow): Standing = when (held?.step) {
            null -> Standing(Transport.NO_MEDIA_PRESENT)
            Held.Step.ASKING -> Standing(if (held.play) Transport.TRANSITIONING else Transport.STOPPED)
            Held.Step.STOPPED -> Standing(Transport.STOPPED, positionMs = held.startAtMs)
            Held.Step.REFUSED -> Standing(Transport.STOPPED, failed = true)
            Held.Step.GIVEN -> if (now.load == held.load) given(now) else Standing(Transport.TRANSITIONING)
        }

        private fun given(now: TvPlayerNow): Standing {
            val transport = when {
                now.failure != null || now.ended -> Transport.STOPPED
                !now.playing -> Transport.PAUSED_PLAYBACK
                now.buffering -> Transport.TRANSITIONING
                else -> Transport.PLAYING
            }
            return Standing(transport, now.failure != null, now.positionMs, now.durationMs)
        }
    }
}
