package com.dewijones92.totum.ai

import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.ask.WhoseWords
import com.dewijones92.totum.data.morning.MorningResult
import org.junit.Assert.assertEquals
import org.junit.Test

class TheMorningLineQuotesNothingTest {

    private fun lineOf(failed: AskOutcome.Failed?) = detailOf(
        MorningResult(null, picksFailed = failed, digestLines = listOf("Two talks"), news = 2, digestFromAi = true),
        forYouFailed = "For you failed",
    )

    @Test
    fun `words of the AI are not in the line of the last run, and Totum's own are`() {
        assertEquals("For you failed · 2 new", lineOf(AskOutcome.Failed("❌ no structured answer: In Our Tent")))
        assertEquals("❌ No home server · 2 new", lineOf(AskOutcome.Failed("❌ No home server", WhoseWords.Totums)))
        assertEquals("2 new", lineOf(null))
    }
}
