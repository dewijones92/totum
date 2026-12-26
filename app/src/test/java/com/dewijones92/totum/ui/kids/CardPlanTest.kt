package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Reading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardPlanTest {
    private fun plans() = Reading.entries.flatMap { reading ->
        Language.entries.map { CardPlan(Written(KidsSettings(reading = reading)).high(it)) }
    }

    @Test
    fun `the picture stands above its word and stays inside the card`() = plans().forEach { plan ->
        assertTrue("it covers the picture", plan.floor <= 1f - plan.tag + CLOSE)
        assertTrue("the picture leaves the card", plan.floor - plan.picture >= 0f)
        assertTrue("the picture is only ${plan.picture} of the card", plan.picture >= 0.58f)
    }

    @Test
    fun `a word that grows stays out of the card below it`() = plans().forEach { plan ->
        val below = plan.tagEnds(1f + GROWS) - 1f
        assertTrue("$below of the largest card", below * LARGEST_CARD.value <= CARD_GAP.value)
    }

    @Test
    fun `without words a card is what it was`() {
        val plan = CardPlan(Written(KidsSettings(written = false)).high(Language.WELSH))
        assertEquals(0.68f, plan.picture, CLOSE)
        assertEquals(0.87f, plan.floor, CLOSE)
    }

    private companion object {
        const val CLOSE = 0.001f
    }
}
