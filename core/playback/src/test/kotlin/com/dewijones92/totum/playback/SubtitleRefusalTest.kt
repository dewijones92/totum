package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubtitleRefusalTest {

    private val captions = "https://www.youtube.com/api/timedtext?v=C4Sq3Rot8FU&lang=en&fmt=ttml"

    @Test
    fun `any refusal of the captions counts, so the picture never waits for them`() {
        listOf(429, 403, 404, 410, 500, 503).forEach { status ->
            assertTrue("$status", isRefusedSubtitle(status, captions))
        }
        assertFalse("a lost connection is not a refusal", isRefusedSubtitle(null, captions))
        assertFalse("the picture's own refusal is not theirs", isRefusedSubtitle(403, PICTURE))
        assertFalse(isRefusedSubtitle(429, PICTURE))
    }

    @Test
    fun `a refusal is answered with an empty file in the format asked for`() {
        assertTrue(String(emptySubtitleFor(captions)).contains("<tt "))
        assertEquals("WEBVTT\n\n", String(emptySubtitleFor(captions.replace("fmt=ttml", "fmt=vtt"))))
    }

    @Test
    fun `the log says which subtitles were refused`() {
        assertEquals("\"en\"", captionLanguage(captions))
        assertEquals("\"en\" translated to \"cy\"", captionLanguage("$captions&tlang=cy"))
        assertEquals("\"unnamed\"", captionLanguage("https://www.youtube.com/api/timedtext?v=x"))
    }

    private companion object {
        const val PICTURE = "https://rr2---sn-x.googlevideo.com/videoplayback?itag=18"
    }
}
