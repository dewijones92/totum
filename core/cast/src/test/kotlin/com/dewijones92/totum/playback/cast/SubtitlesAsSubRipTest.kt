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

    @Test
    fun `an hour written with one digit is still an hour`() {
        listOf("1:02:03.000 --> 1:02:04.500", "1:02:03,000 --> 1:02:04,500").forEach { times ->
            assertEquals("1\n01:02:03,000 --> 01:02:04,500\nOne\n", SubtitleFiles.subRipOf("WEBVTT\n\n$times\nOne\n"))
        }
        assertEquals(
            "1\n100:02:03,000 --> 100:02:04,000\nOne\n",
            SubtitleFiles.subRipOf("WEBVTT\n\n100:02:03.000 --> 100:02:04.000\nOne\n"),
        )
    }

    @Test
    fun `an apostrophe written as a number reaches the TV as an apostrophe`() {
        val vtt = "WEBVTT\n\n00:01.000 --> 00:02.000\nIt&#39;s &quot;here&quot;&lrm;\n"

        assertEquals("1\n00:00:01,000 --> 00:00:02,000\nIt's \"here\"\n", SubtitleFiles.subRipOf(vtt))
    }
}
