package com.dewijones92.totum.data.labels

import com.dewijones92.totum.domain.LabelSource
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Said
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The traps that a review found, each beside a sentence of the same kind that does count. */
class LabelJudgeTest {
    private fun words(title: String = "Tide tables", description: String? = null) =
        MakersWords(MediaItemId("a"), title, description, "The Lamp Room")

    private fun said(words: MakersWords): Said = LabelJudge.judge(words).getValue(LabelSource.DESCRIPTION)

    private fun titlesOfConversations(vararg titles: String) = titles.filter { said(words(it)).voices != null }

    private fun clipsThatBegin(vararg descriptions: String) =
        descriptions.filter { said(words(description = it)).clip != null }

    @Test
    fun `where every word has a capital a capital is nobody's name`() {
        assertEquals(
            listOf("Ada Brook talks to Bo Finch about lamps"),
            titlesOfConversations(
                "How to Talk to Anyone",
                "How to Speak With Confidence",
                "Talking to Your Cat",
                "When I Talk to Strangers",
                "Ada Brook talks to Bo Finch about lamps",
            ),
        )
    }

    @Test
    fun `advice about talking is not a talk`() {
        assertEquals(
            listOf("Panel discussion: who keeps the lamps?"),
            titlesOfConversations(
                "How to survive a panel discussion",
                "Learning to talk to God",
                "Tips for the full debate",
                "Panel discussion: who keeps the lamps?",
            ),
        )
    }

    @Test
    fun `a panel with a hyphen is a thing and not a talk`() {
        assertEquals(
            listOf("Panel: who keeps the lamps?"),
            titlesOfConversations(
                "Panel-beating a rusty wing",
                "Round table - oak top, part 2",
                "Panel: who keeps the lamps?",
            ),
        )
    }

    @Test
    fun `a song from an album and a reading from a book are whole`() {
        assertEquals(
            listOf(
                "Taken from our long interview with Ada Brook.",
                "Cut from our 4 hour charity stream.",
                "A clip from Tuesday.",
            ),
            clipsThatBegin(
                "Taken from the new album Paper Boats, out now.",
                "Taken from Paper Boats, out now.",
                "Taken from Paper Boats, stream now: https://example.com/x",
                "Taken from Paper Boats - stream it here",
                "Taken from our song Paper Boats stream on Friday",
                "Taken from Paper Boats, watch the video here",
                "Taken from Paper Boats of course.",
                "Lifted from the forthcoming EP.",
                "An extract from the novel, read by its author.",
                "Taken from her home in 1996, the lamp came back.",
                "Cut from one piece of oak.",
                "Cut from one panel of oak.",
                "Cut from an old shirt to show how a patch holds.",
                "Cut from one sheet of ply in this video.",
                "Taken from our long interview with Ada Brook.",
                "Cut from our 4 hour charity stream.",
                "A clip from Tuesday.",
            ),
        )
    }

    @Test
    fun `show notes in HTML are read as their words`() {
        val notes =
            "<p>A clip from our long&nbsp;talk with <strong>Ada</strong> &amp; Bo&#8217;s&#x21;</p><br/><p>More</p>"
        assertEquals("A clip from our long talk with Ada & Bo’s!", plainWords(notes).lines().first())
        assertEquals(listOf(notes), clipsThatBegin(notes))
        assertEquals("a < b & c", plainWords("a < b & c"))
    }

    @Test
    fun `endless notes are read to a limit`() {
        assertTrue(plainWords("<a ".repeat(400_000)).length <= 20_000)
        val far = "x".repeat(30_000)
        assertEquals(20_000, plainWords(far).length)
    }
}
