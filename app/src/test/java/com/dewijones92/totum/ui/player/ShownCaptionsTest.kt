package com.dewijones92.totum.ui.player

import com.dewijones92.totum.playback.SubtitleChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The button and the second line ask this same question. */
class ShownCaptionsTest {
    private val english = SubtitleChoice("eng", "English")
    private val offered = listOf(SubtitleChoice("cy", "Cymraeg"), english)

    @Test
    fun `a language is found however its code is written, and one that is not there shows none`() {
        assertEquals(english, offered.shownFor("en"))
        assertEquals(english, offered.shownFor("en-GB"))
        assertNull(offered.shownFor("fr"))
        assertNull("captions are off", offered.shownFor(null))
        assertNull(emptyList<SubtitleChoice>().shownFor("en"))
    }
}
