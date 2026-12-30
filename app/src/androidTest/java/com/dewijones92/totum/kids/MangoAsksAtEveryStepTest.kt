package com.dewijones92.totum.kids

import androidx.compose.ui.test.junit4.createComposeRule
import com.dewijones92.totum.ui.kids.KIDS_BLOCK_TAG
import com.dewijones92.totum.ui.kids.KIDS_BOWL_TAG
import com.dewijones92.totum.ui.kids.KIDS_CANDLES_TAG
import com.dewijones92.totum.ui.kids.KIDS_CANDLE_TAG
import com.dewijones92.totum.ui.kids.KIDS_EGG_TAG
import com.dewijones92.totum.ui.kids.KIDS_GO_ON_TAG
import com.dewijones92.totum.ui.kids.KIDS_ICING_TAG
import com.dewijones92.totum.ui.kids.KIDS_LESSON_TAG
import com.dewijones92.totum.ui.kids.KIDS_TOPPING_TAG
import com.dewijones92.totum.ui.kids.KIDS_TRAY_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MangoAsksAtEveryStepTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private val BakingStep.thing: String
        get() = when (this) {
            BakingStep.EGGS -> KIDS_EGG_TAG
            BakingStep.STIR -> KIDS_BOWL_TAG
            BakingStep.OVEN -> KIDS_TRAY_TAG
            BakingStep.ICING -> KIDS_ICING_TAG
            BakingStep.FRUIT -> KIDS_TOPPING_TAG
            BakingStep.CANDLES -> KIDS_CANDLE_TAG
        }

    private fun does(step: BakingStep) = when (step) {
        BakingStep.EGGS -> repeat(Baking.MOST_EGGS) { games.touch("$KIDS_EGG_TAG$it") }
        BakingStep.STIR -> stops.stirs()
        BakingStep.OVEN -> games.touch(KIDS_TRAY_TAG)
        BakingStep.ICING, BakingStep.FRUIT -> games.touch(KIDS_GO_ON_TAG)
        BakingStep.CANDLES -> repeat(games.voyage.candles) { games.touch("$KIDS_CANDLE_TAG$it") }
    }

    private fun askedWithin(ms: Long): List<String> {
        games.pass(THE_FIRST_WORD_MS)
        val before = games.voice.said.size
        games.until(ms) { games.voice.said.size > before }
        return games.voice.said.drop(before).flatten().map { it.word.value }
    }

    private fun looksOn(step: BakingStep) = repeat(A_MINUTE_S) { second ->
        games.pass(A_SECOND_MS)
        assertTrue("$step has no way on after $second seconds", games.stillThere(KIDS_GO_ON_TAG))
    }

    @Test
    fun atEveryStepOfTheBakery() = games.withAnimations(on = false) {
        games.showTheVoyage(stops.at(Stop.BAKERY))
        stops.open(Stop.BAKERY)
        BakingStep.entries.forEach { step ->
            games.until { games.stillThere(step.thing) }
            assertEquals("words said again at $step", 1, askedWithin(BEFORE_MANGO_HELPS_MS).size)
            assertTrue("$step is over before the child did it", games.stillThere(step.thing))
            if (step.free) looksOn(step)
            does(step)
        }
        games.untilItEnds()
        assertTrue("the bakery cannot be finished", Stop.BAKERY in games.voyage.stickers)
    }

    @Test
    fun atEveryFirstStep() = games.withAnimations(on = false) {
        compose.mainClock.autoAdvance = false
        games.showTheVoyage(Voyage(), fromTheVeryStart = true)
        val asked = Lesson.entries.associateWith { lesson ->
            games.until { games.voyage.lesson == lesson }
            games.pass(IT_IS_THERE_MS)
            stops.rubOne("${KIDS_LESSON_TAG}0")
            val words = askedWithin(TEN_SECONDS_MS)
            (1 until lesson.things).forEach { stops.rubOne("$KIDS_LESSON_TAG$it") }
            words
        }
        val expected = mapOf(
            Lesson.FLOWERS to listOf("bee"),
            Lesson.CLOUDS to listOf("rainbow"),
            Lesson.COLOUR to listOf("red"),
            Lesson.WORD to listOf("train"),
        )
        assertEquals(expected, asked)
    }

    @Test
    fun whileThePartyDancesAndTheTrainWaits() = games.withAnimations(on = false) {
        games.showTheVoyage(stops.at(Stop.PARTY))
        compose.mainClock.autoAdvance = false
        stops.open(Stop.PARTY)
        games.until { games.stillThere(KIDS_CANDLES_TAG) }
        games.touch(KIDS_CANDLES_TAG)
        games.until { games.stillThere(KIDS_GO_ON_TAG) }
        assertTrue("nobody dances", games.stillThere(KIDS_GO_ON_TAG))
        assertEquals(listOf("happy-birthday"), askedWithin(TEN_SECONDS_MS))
    }

    @Test
    fun anAskAfterATouchMakesNoPlaceSmaller() = games.withAnimations(on = false) {
        val all = games.settings.languages
        games.progress = Progress().resize(Movement.DRAG, Step.THIRD, all)
        games.showTheVoyage(stops.at(Stop.TOWER))
        compose.mainClock.autoAdvance = false
        stops.open(Stop.TOWER)
        games.until { games.stillThere("${KIDS_BLOCK_TAG}0") }
        games.touch("${KIDS_BLOCK_TAG}0")
        assertEquals(listOf("castle"), askedWithin(TEN_SECONDS_MS))
        assertEquals(Step.THIRD, games.progress.size(Movement.DRAG, all).step)
    }

    private companion object {
        const val IT_IS_THERE_MS = 300L
        const val THE_FIRST_WORD_MS = 4_000L
        const val TEN_SECONDS_MS = 10_000L
        const val BEFORE_MANGO_HELPS_MS = 16_000L
        const val A_SECOND_MS = 1_000L
        const val A_MINUTE_S = 60
    }
}
