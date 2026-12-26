package com.dewijones92.totum.data.spoiler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SpoilerTitlesTest {

    private val titles = listOf(
        "Rinko Hajimoto vs Nolan Drobkovic Highlights | Paris 2026 Round 2",
        "Qualifier Rinko Hajimoto Takes Down Nolan Drobkovic",
        "Alcobar beats Sollner in five sets to lift the title",
        "Sollner Defeats Zorelev 6-4 6-3 | Highlights",
        "Epic comeback: Medlovan saves match points to edge Rovlin",
        "Swirtek v Sobolanka | Final Highlights | Madrid 2026",
        "Gaupp stuns Rybolina in three sets",
        "Drobkovic wins his 25th Grand Slam",
        "Full Match | Navell vs Roed | Roland Garros 2022 Final",
        "Walkover: Frotz withdraws before the semi-final",
        "Medlovan def. Tsirimpas 7-6(4) 6-4",
        "Thriller in Turin: Roed survives Frotz",
        "Zorelev through to the final after a marathon",
        "Press conference | Camilo Alcobar | Wimbledon 2026",
        "Practice session with Jonnik Sollner",
        "Draw ceremony | US Open 2026",
        "Match point | Ramiro Navell | Barcelona",
        "Sobolanka crushes Pergolan 6-0 6-1",
        "Tsirimpas knocked out by qualifier in round one",
        "Radocanu retires injured against Kasarkina",
        "Brutal battle: Rone dominated Drabel in straights",
        "Highlights: Frotz v Paul | Cincinnati 2026",
        "Jaboir upsets Kvetina to reach the quarterfinals",
        "Rovlin thrashes de Mirault 6-2 6-2",
        "Behind the scenes at the ATP Finals",
    )

    private val proposals: List<(String) -> String?> = listOf(
        { null },
        { "" },
        { it },
        { "$it wins" },
        { it.replace(" beats ", " v ") },
        { it.take(20) },
        { "Highlights | Paris" },
        { "Winner announced" },
        { "A great match" },
    )

    @Test
    fun `whatever the model says, a title that is shown never names a result`() {
        titles.forEach { original ->
            proposals.forEach { propose ->
                listOf(true, false, null).forEach { spoils ->
                    val decided = SpoilerRules.decide(original, spoils, propose(original))
                    assertFalse(
                        "\"$original\" (model said $spoils, offered ${propose(original)}) became \"${decided.title}\"",
                        SpoilerRules.reveals(decided.title),
                    )
                }
            }
        }
    }

    @Test
    fun `a title with no result in it that the model also clears is shown exactly as written`() {
        val plain = titles.filterNot(SpoilerRules::reveals)

        assertTrue(plain.isNotEmpty())
        plain.forEach { original ->
            val decided = SpoilerRules.decide(original, false, null)
            assertEquals(original, decided.title)
            assertFalse(decided.spoils)
        }
    }

    @Test
    fun `titles that state a result are caught by a rule, not left to the model`() {
        val stating = listOf(
            "Alcobar beats Sollner in five sets to lift the title",
            "Sollner Defeats Zorelev 6-4 6-3 | Highlights",
            "Gaupp stuns Rybolina in three sets",
            "Drobkovic wins his 25th Grand Slam",
            "Medlovan def. Tsirimpas 7-6(4) 6-4",
            "Radocanu retires injured against Kasarkina",
            "Tsirimpas knocked out by qualifier in round one",
        )

        stating.forEach { original ->
            assertTrue("\"$original\" was not caught", SpoilerRules.reveals(original))
            val decided = SpoilerRules.decide(original, false, null)
            assertTrue("\"$original\" was kept", decided.spoils)
            assertEquals(SpoilerRules.NEUTRAL, decided.title)
        }
    }

    @Test
    fun `titles that name the players and nothing more are left for the model, which hides the order`() {
        val naming = listOf(
            "Swirtek v Sobolanka | Final Highlights | Madrid 2026",
            "Full Match | Navell vs Roed | Roland Garros 2022 Final",
            "Press conference | Camilo Alcobar | Wimbledon 2026",
            "Draw ceremony | US Open 2026",
        )

        naming.forEach { assertFalse("\"$it\" is no result", SpoilerRules.reveals(it)) }
    }
}
