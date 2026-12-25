package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.PoliteGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PoliteSubtitlesTest {

    private var clock = 1_000_000L
    private val gate = PoliteGate(now = { clock }, sleep = { clock += it }, jitter = { 0.5 })
    private val askedWith = mutableListOf<Int>()
    private var status = 200

    private val subtitles = PoliteSubtitles(
        gate = { gate },
        fetch = { _, _ ->
            askedWith += gate.inFlight
            UpstreamReply(status, "text/vtt", null, 0) { ByteArray(0).inputStream() }
        },
        now = { clock },
    )

    @Test
    fun `subtitles from YouTube take a place in the one gate and others do not`() {
        subtitles.get(FROM_YOUTUBE, null)
        subtitles.get("http://192.168.1.2:8000/film.en.vtt", null)

        assertEquals(listOf(1, 0), askedWith)
        assertEquals("the place is given back", 0, gate.inFlight)
    }

    @Test
    fun `a refusal slows every YouTube call down, and the next subtitles are not even asked for`() {
        status = 429

        assertEquals(429, subtitles.get(FROM_YOUTUBE, null).status)
        assertTrue("the whole app hears of it", gate.slowDown.value != null)

        assertEquals("the TV is answered at once", 429, subtitles.get(FROM_YOUTUBE, null).status)
        assertEquals(1, askedWith.size)
    }

    private companion object {
        const val FROM_YOUTUBE = "https://www.youtube.com/api/timedtext?lang=en&fmt=vtt"
    }
}
