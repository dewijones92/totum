package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitlesAsSubRipTest {

    @Test
    fun `numbers, times and plain words are what is left of it`() {
        val vtt = """
            WEBVTT

            NOTE nobody sees this

            first
            00:01.000 --> 00:02.500 line:85%,end align:center
            <v Boat>One &amp; <i>two</i>
            and three

            01:00:03.250 --> 01:00:04.000
            Four
        """.trimIndent()

        assertEquals(
            """
            1
            00:00:01,000 --> 00:00:02,500
            One & <i>two</i>
            and three

            2
            01:00:03,250 --> 01:00:04,000
            Four

            """.trimIndent(),
            SubtitleFiles.subRipOf(vtt),
        )
    }
}
