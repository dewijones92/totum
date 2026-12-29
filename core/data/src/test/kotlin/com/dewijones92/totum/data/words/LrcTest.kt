package com.dewijones92.totum.data.words

import com.dewijones92.totum.data.transcript.Cue
import org.junit.Assert.assertEquals
import org.junit.Test

class LrcTest {

    @Test
    fun `each line runs until the next, and an empty time ends one`() {
        val text = """
            [ar:Nobody]
            [00:01.00]la one
            [00:04.50] la two
            [00:06.00]
            [00:09.123]la three
        """.trimIndent()

        assertEquals(
            listOf(Cue(1_000, 4_500, "la one"), Cue(4_500, 6_000, "la two"), Cue(9_123, 30_000, "la three")),
            Lrc.parse(text, songMs = 30_000),
        )
    }

    @Test
    fun `a chorus with several times comes at each of them, in order`() {
        val lines = Lrc.parse("[00:01.00][00:09.00]la chorus\n[00:05.0]la verse", songMs = null)

        assertEquals(listOf("la chorus", "la verse", "la chorus"), lines.map { it.text })
        assertEquals(listOf(1_000L, 5_000L, 9_000L), lines.map { it.startMs })
        assertEquals("the last line of an unknown length stays a while", 19_000L, lines.last().endMs)
    }

    @Test
    fun `an offset moves all of it, and never before the start`() {
        assertEquals(listOf(4_800L), Lrc.parse("[offset:+200]\n[00:05.00]la", 9_000).map { it.startMs })
        assertEquals(listOf(5_200L), Lrc.parse("[offset:-200]\n[00:05.00]la", 9_000).map { it.startMs })
        assertEquals(listOf(0L), Lrc.parse("[offset:900]\n[00:00.50]la", 9_000).map { it.startMs })
    }

    @Test
    fun `rows with one time are one line, and none is lost`() {
        val two = Lrc.parse("[00:01.00]la one\n[00:01.00]la two\n[00:04.00]la three", 9_000)
        assertEquals(listOf(Cue(1_000, 4_000, "la one\nla two"), Cue(4_000, 14_000, "la three")), two)

        assertEquals("la\nli", Lrc.parse("[00:00.00]la\n[00:00.00]\n[00:00.00]li", 9_000).single().text)
    }

    @Test
    fun `the times of single words are left out of the words`() {
        assertEquals("la one two", Lrc.parse("[00:01.00] <00:01.00> la <00:02.00>one <00:03>two", 9_000).single().text)
    }

    @Test
    fun `text with no times has no lines`() {
        assertEquals(emptyList<Cue>(), Lrc.parse("la one\n[Chorus]\n[00:xx]la two", 9_000))
    }
}
