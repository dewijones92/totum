package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptionsThatWereSentTest {

    private val offered = listOf("en", "cy").map { CastSubtitleSource("https://example.com/$it.vtt", it, it) }

    @Test
    fun `another language it has is another caption, and one it does not have is none`() {
        val given = CaptionsGiven(offered, "en")

        assertEquals(0, given.shown)
        assertEquals(1, given.shownFor("cy"))
        assertNull(given.shownFor(null))
        assertNull(given.shownFor("fr"))
    }
}
