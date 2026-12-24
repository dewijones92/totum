package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.LogOnChange
import com.dewijones92.totum.data.targets.NoCaptions
import com.dewijones92.totum.data.targets.TargetCaptions
import com.dewijones92.totum.playback.CaptionChoice
import com.dewijones92.totum.playback.cast.CastSubtitleSource

internal class StreamCaptions(val tracks: List<CastSubtitleSource> = emptyList(), val whyNone: NoCaptions? = null)

internal class DeckCaptions(private val label: String, private val player: TargetPlayer) {

    private class Sent(val itemId: String, val tracks: Int, val whyNone: NoCaptions?, val listedByMs: Long)

    @Volatile
    private var sent: Sent? = null
    private val told = LogOnChange("targets")

    fun begin(itemId: String, stream: TargetStream, picture: Boolean, startAtMs: Long) {
        sent = if (picture) {
            Sent(itemId, stream.cast?.subtitles.orEmpty().size, stream.noCaptions, startAtMs + LISTED_WITHIN_MS)
        } else {
            null
        }
    }

    fun end() {
        sent = null
    }

    fun state(choice: CaptionChoice): TargetCaptions {
        val offered = player.captionsOffered
        val now = sent
        val why = now?.takeIf { offered.isEmpty() }?.let(::whyNone)
        if (now != null) {
            told.log(
                label,
                "dewidebug $label: ${now.itemId}: ${now.tracks} subtitle track(s) sent, offered=$offered, " +
                    "why none=${why ?: "nothing to explain"}",
            )
        }
        return TargetCaptions(choice.on, choice.language, offered, player.captionsShown, why?.name)
    }

    private fun whyNone(now: Sent): NoCaptions? = now.whyNone ?: NoCaptions.NOT_LISTED.takeIf {
        now.tracks > 0 && (player.positionMs ?: 0) >= now.listedByMs
    }

    private companion object {
        const val LISTED_WITHIN_MS = 5_000L
    }
}
