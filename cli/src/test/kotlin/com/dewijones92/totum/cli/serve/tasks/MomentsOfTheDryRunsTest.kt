package com.dewijones92.totum.cli.serve.tasks

import com.dewijones92.totum.data.digest.TranscriptAnswer
import com.dewijones92.totum.data.digest.TranscriptAskRequest
import com.dewijones92.totum.data.digest.TranscriptMoment
import org.junit.Assert.assertEquals
import org.junit.Test

class MomentsOfTheDryRunsTest {

    private fun kept(case: String, givenSec: Int, quote: String): Int? {
        val asked = InventedProgrammes.all.getValue(case)
        val request = TranscriptAskRequest(
            asked.programme.title,
            asked.programme.durationSec,
            asked.question,
            asked.sent(),
        )
        val raw = TranscriptAnswer(true, "They do.", listOf(TranscriptMoment(givenSec, quote)))
        return TranscriptPrompts.enforcedAnswer(request, raw).moments.singleOrNull()?.atSec
    }

    private val late = "3-hours-late-common-words"
    private val painted = "the colour we painted the boat deck in the end"
    private val white = "for a while the plan was to paint the boat deck white"
    private val frames = "the bees filled nineteen frames of honey in that first summer"
    private val newEngine = "the new engine cost three thousand one hundred"
    private val cooper = "a retired cooper called Halloran who taught us to steam"
    private val oldEngine = "the old engine cost eight hundred and it never ran twice"

    @Test
    fun `a moment whose second the model misread lands where it was said`() {
        assertEquals(10_080, kept(late, 2_880, painted))
        assertEquals(4_200, kept(late, 600, white))
        assertEquals(8_040, kept("4-hours-middle-common-words", 134, "$frames, nineteen"))
        assertEquals(23_460, kept("7-hours-late", 391, newEngine))
        assertEquals(6_000, kept("7-hours-what-is-it-about", 2_400, oldEngine))
    }

    @Test
    fun `a misread moment said in several places is dropped, not guessed`() {
        assertEquals(null, kept("7-hours-what-is-it-about", 140, "my sister spent a week on the wood for the rail"))
    }

    @Test
    fun `a moment whose second was right stays there, also where the lines before it share its words`() {
        assertEquals(10_080, kept(late, 10_080, painted))
        assertEquals(4_200, kept(late, 4_200, white))
        assertEquals(8_040, kept("4-hours-middle-common-words", 8_040, frames))
        assertEquals(6_000, kept("7-hours-what-is-it-about", 6_000, oldEngine))
        assertEquals(720, kept("3-hours-early-common-words", 720, cooper))
    }
}
