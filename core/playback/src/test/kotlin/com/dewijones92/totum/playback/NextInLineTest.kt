package com.dewijones92.totum.playback

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.SubtitleFormat
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.domain.SkipSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class NextInLineTest {

    private fun armed(id: String, uri: String = "https://x/$id", audio: String? = null) =
        NextInLine.Armed(ItemContext.NONE.copy(id = id), uri, audio)

    @Test
    fun `crossing to the armed item hands it over and leaves nothing armed`() {
        val line = NextInLine()
        line.arm(armed("b"))

        assertEquals("b", line.crossedTo("b")?.context?.id)
        assertNull(line.armed)
    }

    @Test
    fun `crossing to something else is not the armed item`() {
        val line = NextInLine()
        line.arm(armed("b"))

        assertNull(line.crossedTo("c"))
        assertEquals("b", line.armed?.context?.id)
    }

    @Test
    fun `the queue's play of the same stream is adopted once`() {
        val line = NextInLine()
        line.arm(armed("b", audio = "https://x/b-audio"))
        line.crossedTo("b")

        assertEquals("b", line.adopt("b", "https://x/b", "https://x/b-audio")?.id)
        assertNull(line.adopt("b", "https://x/b", "https://x/b-audio"))
    }

    @Test
    fun `an item that follows without a gap goes on with what it was put in line with`() {
        val welsh = SubtitleTrack("cy", "Cymraeg", HttpUrl.of("https://x/cy.vtt"), false, SubtitleFormat.VTT)
        val sponsor = listOf(SkipSegment(10.seconds, 30.seconds))
        val newer = listOf(SkipSegment(10.seconds, 31.seconds))
        val inLine = ItemContext.NONE.copy(id = "b", skipSegments = sponsor)
        val asked = ItemContext.NONE.copy(id = "b", subtitles = listOf(welsh))

        assertEquals("the player has none", emptyList<SubtitleTrack>(), asked.asPutInLine(inLine).subtitles)
        assertEquals("known already", sponsor, asked.asPutInLine(inLine).skipSegments)
        assertEquals("newer ones count", newer, asked.copy(skipSegments = newer).asPutInLine(inLine).skipSegments)
        assertEquals("one that is built again has what was asked for", asked, asked.asPutInLine(null))
    }

    @Test
    fun `a play of a different stream of the same item is rebuilt, not adopted`() {
        val line = NextInLine()
        line.arm(armed("b"))
        line.crossedTo("b")

        assertNull(line.adopt("b", "https://x/b-720p", null))
    }

    @Test
    fun `nothing is adopted when the player never crossed`() {
        val line = NextInLine()
        line.arm(armed("b"))

        assertNull(line.adopt("b", "https://x/b", null))
    }

    @Test
    fun `a rebuild drops what was armed and what could be adopted`() {
        val line = NextInLine()
        line.arm(armed("b"))
        line.forgetOnRebuild("a")

        assertNull(line.armed)
        assertNull(line.crossedTo("b"))
    }

    @Test
    fun `disarming says what was armed, and disarming nothing says nothing`() {
        val line = NextInLine()
        line.arm(armed("b"))

        assertEquals("b", line.disarm("queue changed")?.context?.id)
        assertNull(line.disarm("again"))
    }
}
