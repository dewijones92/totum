package com.dewijones92.totum.data.labels.voices

import com.dewijones92.totum.data.transcript.Cue
import com.dewijones92.totum.domain.SkipSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/** Lines of ten seconds each, 41 letters long: line 7 says "and this is what the lamp keeper told 007". */
class PieceOfTalkTest {
    private fun line(n: Int, text: String = "and this is what the lamp keeper told %03d".format(n)) =
        Cue(n * 10_000L, (n + 1) * 10_000L, text)

    private fun talk(count: Int = 100, advert: IntRange = IntRange.EMPTY) =
        (0 until count).map {
            if (it in advert) line(it, "buy the Glimworth lamp and it is yours %03d".format(it)) else line(it)
        }

    private fun section(from: Double, to: Double) = SkipSegment(from.seconds, to.seconds)

    private fun sent(cues: List<Cue>, vararg sections: SkipSegment): String =
        (PieceOfTalk.of(cues, sections.toList()) as PieceOfTalk.Words).text

    private fun nothing(cues: List<Cue>, vararg sections: SkipSegment): VoicesOutcome =
        (PieceOfTalk.of(cues, sections.toList()) as PieceOfTalk.Nothing).why

    @Test
    fun `the middle thousand letters are sent`() {
        val text = sent(talk())
        assertEquals(1_000, text.length)
        assertTrue(text, "told 049" in text && "told 050" in text)
        assertFalse(text, "told 030" in text || "told 070" in text)
    }

    @Test
    fun `an advert in the very middle goes out first, and the middle is that of what is left`() {
        val with = talk(advert = 44..55)
        assertTrue("the advert is where the middle is", "Glimworth" in sent(with))
        val text = sent(with, section(440.0, 560.0))
        assertFalse(text, "Glimworth" in text)
        assertEquals(1_000, text.length)
        assertTrue(text, "told 043 and this is what the lamp keeper told 056" in text)
    }

    @Test
    fun `a line that only touches a section goes out whole`() {
        val text = sent(talk(), section(495.0, 505.0))
        assertFalse(text, "told 049" in text || "told 050" in text)
        assertTrue(text, "told 048 and" in text && "told 051" in text)
    }

    @Test
    fun `a section that begins where a line ends does not touch it`() {
        val text = sent(talk(), section(490.0, 500.0))
        assertTrue(text, "told 048 and this is what the lamp keeper told 050" in text)
    }

    @Test
    fun `sections that overlap take out all that either of them covers`() {
        val text = sent(talk(advert = 44..55), section(440.0, 520.0), section(500.0, 560.0), section(450.0, 460.0))
        assertFalse(text, "Glimworth" in text)
        assertTrue(text, "told 043 and this is what the lamp keeper told 056" in text)
    }

    @Test
    fun `when nearly all is a section nothing is sent, not even the advert`() {
        assertEquals(VoicesOutcome.NEARLY_ALL_SKIPPED, nothing(talk(), section(0.0, 900.0)))
    }

    @Test
    fun `too few words, and words that are not English, are not sent`() {
        assertEquals(VoicesOutcome.TOO_SHORT, nothing(talk(count = 14)))
        assertEquals("all of a short one", 629, sent(talk(count = 15)).length)
        val welsh = (0 until 100).map { line(it, "mae ceidwad y goleudy yn dweud ei hanes wrthym ni heno") }
        assertEquals(VoicesOutcome.NOT_ENGLISH, nothing(welsh))
    }

    @Test
    fun `a line with no length of its own counts from where it begins`() {
        val points = talk().map { it.copy(endMs = it.startMs) }
        val text = sent(points, section(440.0, 560.0))
        assertTrue(text, "told 043 and this is what the lamp keeper told 056" in text)
    }
}
