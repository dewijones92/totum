package com.dewijones92.totum.data.spoiler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpoilerRulesTest {

    @Test
    fun `result words, hype words and scores are spotted`() {
        listOf(
            "Alcobar beats Sollner in Paris",
            "Qualifier Rinko Hajimoto Takes Down Nolan Drobkovic and wins",
            "Sollner d. Alcobar | Final",
            "Alcobar def. Sollner",
            "Alcobar v Sollner 6-4 6-3",
            "Sollner v Zorelev 7-6(5)",
            "A five-set BATTLE!",
            "Won in straight sets",
            "MARATHON Classic!",
            "Zorelev shares a laugh after Final defeat",
            "Muchova saves THREE championship points",
            "Sollner reacts to retaining his Championship",
        ).forEach { assertTrue("should reveal: $it", SpoilerRules.reveals(it)) }
    }

    @Test
    fun `plain titles, initials and dates are not taken for results`() {
        listOf(
            "Camilo Alcobar vs Tobin Frotz Highlights | Paris 2026 Quarter-Finals",
            "D. Medlovan v A. Zorelev | Round 2",
            "Premier League 2013-14 review",
            "Extreme Cushions Ep 3 | Speed & Control | ATP X Yokohama",
            "Winners That Are Out of This Pantry",
            "Final press conference | Wimbledon 2026",
            "Draw ceremony 12:30-13:30",
        ).forEach { assertFalse("should not reveal: $it", SpoilerRules.reveals(it)) }
    }

    @Test
    fun `a title with nothing in it that the model also clears is kept as written`() {
        val decided = SpoilerRules.decide("Alcobar Road To Turin", spoils = false, proposed = "Alcobar Road To Turin")
        assertEquals("Alcobar Road To Turin", decided.title)
        assertFalse(decided.spoils)
    }

    @Test
    fun `a rewrite is used when the title spoils and the rewrite is clean`() {
        val decided = SpoilerRules.decide(
            "Camilo Alcobar GOD MODE COMEBACK vs Frotz | Paris 2026",
            spoils = true,
            proposed = "Camilo Alcobar v Frotz | Paris 2026",
        )
        assertEquals("Camilo Alcobar v Frotz | Paris 2026", decided.title)
        assertTrue(decided.spoils)
    }

    @Test
    fun `the model saying a title is fine does not beat a rule that sees a result`() {
        val title = "MARATHON Classic! | Drobkovic vs Aubert-Allossane"
        val decided = SpoilerRules.decide(title, false, "Drobkovic v Aubert-Allossane")
        assertEquals("Drobkovic v Aubert-Allossane", decided.title)
        assertTrue(decided.spoils)
    }

    @Test
    fun `a rewrite that still names a result is replaced by the neutral title`() {
        val decided = SpoilerRules.decide("Alcobar beats Sollner", true, "Alcobar wins vs Sollner")
        assertEquals(SpoilerRules.NEUTRAL, decided.title)
    }

    private fun rewritten(original: String, proposed: String) = SpoilerRules.decide(original, true, proposed).title

    @Test
    fun `a stage goes with a name alone, because it says that they got there`() {
        val original = "Miri Tollan Survives Five-Set Epic To Reach Final!"
        listOf("Miri Tollan - Final", "Miri Tollan Final", "Miri Tollan, in the final", "Miri Tollan (Final)")
            .forEach { assertEquals(it, "Miri Tollan", rewritten(original, it)) }
        val rounds = listOf("R16", "last 16", "last-16", "second round", "round 2")
        (listOf("semi-final", "Semis", "quarter finals") + rounds).forEach {
            assertEquals(it, "Almstedt", rewritten("Almstedt through to third straight semi", "Almstedt, $it"))
        }
        assertEquals("Corvane's speech", rewritten("Corvane in tears after win", "Corvane's speech after the final"))
        assertEquals(SpoilerRules.NEUTRAL, rewritten("Tollan wins to reach the final", "The final"))
    }

    @Test
    fun `a stage stays where both sides are named, unless it is the one that somebody got to`() {
        val final = "Almstedt v Corvane | Harrow Bay Open Final Highlights"
        assertEquals(final, rewritten("Corvane d. Almstedt 6-4 7-5 | Harrow Bay Open Final Highlights", final))
        assertEquals("Bexley v Rell, R16", rewritten("Rell beats Bexley, R16", "Bexley v Rell, R16"))
        val semi = "Almstedt v Corvane, semi-final"
        assertEquals(semi, rewritten("Corvane beats Almstedt in the semi-final to reach the final", semi))
        assertEquals(
            "Almstedt v Corvane",
            rewritten("Corvane beats Almstedt to reach the final", "Almstedt v Corvane, final"),
        )
    }

    @Test
    fun `somebody who got to a stage is a result, also when the model says that the title is fine`() {
        listOf(
            "Tollan reaches Harrow Bay semi-final" to "Tollan reaches Harrow Bay",
            "Corvane's emotional speech after the final" to "Corvane's emotional speech",
            "Almstedt books place in the final" to "Almstedt books place",
        ).forEach { (title, shown) ->
            val decided = SpoilerRules.decide(title, false, title)
            assertEquals(shown, decided.title)
            assertTrue(title, decided.spoils && decided.overridesModel)
        }
    }

    @Test
    fun `a final that is no match is left alone`() {
        listOf(
            "The final chapter of Lamp Street",
            "Final Fantasy music night",
            "Reaching the final chapter",
            "Harrow Bay Open: quarter-final order of play",
            "Semi truck pull",
            "A walk through the last 20 years of Harrow Bay",
            "Through the last four days of the harvest",
        ).forEach { assertEquals(it, SpoilerRules.decide(it, false, it).title) }
        val tour = "Behind the scenes at the ATP Finals"
        assertEquals(tour, rewritten("Epic day behind the scenes at the ATP Finals", tour))
        val minutes = "Tollan: last 10 minutes"
        assertEquals(minutes, rewritten("Tollan beats Rell: epic last 10 minutes", minutes))
        val reading = "Tollan reads the final chapter"
        assertEquals(reading, rewritten("Tollan wins hearts and reads the final chapter", reading))
    }

    @Test
    fun `no rewrite for a spoiling title gives the neutral title`() {
        assertEquals(SpoilerRules.NEUTRAL, SpoilerRules.decide("Alcobar beats Sollner", true, "").title)
        assertEquals(SpoilerRules.NEUTRAL, SpoilerRules.decide("Alcobar beats Sollner", null, null).title)
    }

    @Test
    fun `a rewrite that shares no word with the title is invented and is dropped`() {
        val decided = SpoilerRules.decide("Alcobar beats Sollner", true, "Ferrano v Navell")
        assertEquals(SpoilerRules.NEUTRAL, decided.title)
    }

    @Test
    fun `a rewrite much longer than the title is dropped`() {
        val longer = "Alcobar v Sollner in an exciting match at the Paris Masters"
        val decided = SpoilerRules.decide("Alcobar beats Sollner", true, longer)
        assertEquals(SpoilerRules.NEUTRAL, decided.title)
    }

    @Test
    fun `the model saying spoils with a clean title and no result words still uses the rewrite`() {
        val decided = SpoilerRules.decide("Sollner vs Alcobar Highlights", true, "Alcobar v Sollner Highlights")
        assertEquals("Alcobar v Sollner Highlights", decided.title)
    }
}
