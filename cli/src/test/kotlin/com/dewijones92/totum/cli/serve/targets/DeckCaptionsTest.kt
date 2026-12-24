package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.NoCaptions
import com.dewijones92.totum.data.targets.noneBecause
import com.dewijones92.totum.playback.CaptionChoice
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.CastSubtitleSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeckCaptionsTest {

    private class Player : TargetPlayer {
        var offered: List<String> = emptyList()
        override var positionMs: Long? = 0
        override val captionsOffered: List<String> get() = offered
        override fun play(request: PlayRequest) = Unit
        override fun pause(paused: Boolean) = Unit
        override fun seek(positionMs: Long) = Unit
        override fun volume(percent: Int) = Unit
        override val volumePercent: Int? = null
        override fun stop() = Unit
        override val durationMs: Long? = null
        override var onEnded: (failed: Boolean) -> Unit = {}
    }

    private val player = Player()
    private val captions = DeckCaptions("tv", player)
    private val choice = CaptionChoice()

    private fun stream(vararg languages: String, whyNone: NoCaptions? = null) = TargetStream(
        "https://film",
        CastItem(
            mediaId = "film",
            uri = "https://film",
            listening = false,
            durationMs = null,
            subtitles = languages.map { CastSubtitleSource("https://film/$it.vtt", it, it) },
        ),
        whyNone,
    )

    private fun why() = captions.state(choice).noneBecause

    @Test
    fun `the reason a film has none is told at once, and goes when it stops`() {
        assertNull(why())

        captions.begin("film", stream(whyNone = NoCaptions.PICTURE_ONLY), picture = true, startAtMs = 0)
        assertEquals(NoCaptions.PICTURE_ONLY, why())

        captions.end()
        assertNull(why())
    }

    @Test
    fun `tracks that were sent count as refused only once the film has moved on without them`() {
        captions.begin("film", stream("en"), picture = true, startAtMs = 60_000)
        assertNull(why())

        player.positionMs = 62_000
        assertNull(why())

        player.positionMs = 66_000
        assertEquals(NoCaptions.NOT_LISTED, why())

        player.offered = listOf("en")
        assertNull(why())
        assertEquals(listOf("en"), captions.state(choice).offered)
    }

    @Test
    fun `nothing is explained for sound alone, or when nobody knows why`() {
        player.positionMs = 600_000
        captions.begin("film", stream("en"), picture = false, startAtMs = 0)
        assertNull(why())

        captions.begin("clip", stream(), picture = true, startAtMs = 0)
        assertNull(why())
    }
}
