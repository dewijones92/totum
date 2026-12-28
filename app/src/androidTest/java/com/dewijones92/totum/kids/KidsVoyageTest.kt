package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.theme.KidsPaints
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.assertWordsShowWhole
import com.dewijones92.totum.ui.kids.KIDS_AGAIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_BOWL_TAG
import com.dewijones92.totum.ui.kids.KIDS_CANDLES_TAG
import com.dewijones92.totum.ui.kids.KIDS_CANDLE_TAG
import com.dewijones92.totum.ui.kids.KIDS_EGG_TAG
import com.dewijones92.totum.ui.kids.KIDS_FIELD_TAG
import com.dewijones92.totum.ui.kids.KIDS_GO_ON_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_ICING_TAG
import com.dewijones92.totum.ui.kids.KIDS_LANGUAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_MAP_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAINT_TAG
import com.dewijones92.totum.ui.kids.KIDS_PLANE_TAG
import com.dewijones92.totum.ui.kids.KIDS_PUMPKIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_SCENE_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_TOPPING_TAG
import com.dewijones92.totum.ui.kids.KIDS_TO_THE_MAP_TAG
import com.dewijones92.totum.ui.kids.KIDS_TRAY_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORD_TAG
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class KidsVoyageTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val hasTextLayout = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
    private val friends = listOf(Passenger.Ours("🐔", WordId("hen")), Passenger.Ours("🐮", WordId("cow")))
    private val icing = Line(WordId("blue"), (0..10).map { Dot(0.15f + it * 0.07f, 0.7f + 0.03f * (it % 2)) })
    private val berries = listOf(Topping("🍓", Dot(0.35f, 0.32f)), Topping("🍇", Dot(0.6f, 0.33f)))
    private val cake = Cake(layers = 2, listOf(icing), berries, candles = 3)
    private val packed = Voyage(train = Stop.FLIGHT, luggage = Luggage(friends, cake))

    private fun open(stop: Stop) = games.touch("$KIDS_STOP_TAG${stop.name.lowercase()}")

    private fun theMapIsBack() = compose.onNodeWithTag(KIDS_MAP_TAG).assertIsDisplayed()

    private fun theMapIsGone() = compose.onNodeWithTag(KIDS_MAP_TAG).assertDoesNotExist()

    private fun bells() = games.voice.before.count { it === Noise.BELL.sound }

    private fun timesSaid(word: WordId) = games.voice.said.flatten().count { it.word == word }

    @Test
    fun theMapHasFivePlacesAndTheGamesAreOneOfThem() {
        games.showTheVoyage(Voyage())
        games.assertBigEnough(count = 5, games.stops())
        TestShots.take("kids-map")
        open(Stop.PARTY)
        theMapIsBack()
        assertEquals("no game before its place is touched", emptyList<Float>(), games.cards())
        games.touch("${KIDS_STOP_TAG}games")
        theMapIsGone()
        games.assertBigEnough(count = 4)
        TestShots.take("kids-map-games")
        games.touch(KIDS_TO_THE_MAP_TAG)
        theMapIsBack()
    }

    @Test
    fun theMapOnATabletAndSideways() {
        games.showTheVoyage(packed.copy(stickers = setOf(Stop.PATCH, Stop.BAKERY)), widthDp = 1280, heightDp = 800)
        games.assertBigEnough(count = 5, games.stops())
        TestShots.take("kids-map-tablet")
        games.turn(widthDp = 800, heightDp = 360)
        compose.waitForIdle()
        games.assertBigEnough(count = 5, games.stops())
        TestShots.take("kids-map-sideways")
    }

    @Test
    fun theMapAtNight() {
        games.showTheVoyage(packed.copy(stickers = Stop.entries.toSet(), lastCake = cake), dark = true)
        TestShots.take("kids-map-night")
    }

    @Test
    fun theTractorFetchesThreeAndThePumpkinsRideAlong() {
        games.showTheVoyage(Voyage())
        open(Stop.PATCH)
        TestShots.take("kids-patch")
        val squeaks = games.voice.squeaks
        PumpkinField.of(ride = 0).finds.forEach { find ->
            val field = compose.onNodeWithTag(KIDS_FIELD_TAG)
            val word = (find.what as Passenger.Ours).word
            val asked = timesSaid(word)
            field.performTouchInput { click(Offset(width * find.at.x, height * find.at.y)) }
            games.pass(ms = 3_000)
            assertEquals("${find.what} was not said again when it was fetched", asked + 1, timesSaid(word))
        }
        assertTrue("nobody cheered for who got on", games.voice.squeaks > squeaks)
        TestShots.take("kids-patch-wagons")
        theMapIsGone()
        assertEquals(Stop.PATCH, games.voyage.train)
        assertEquals(emptyList<Passenger>(), games.voyage.luggage.friends)
        PumpkinSize.entries.forEach { games.touch("$KIDS_PUMPKIN_TAG${it.name}") }
        games.pass(ms = 2_000)
        theMapIsBack()
        assertEquals(Stop.BAKERY, games.voyage.train)
        assertEquals(friends, games.voyage.luggage.friends)
    }

    @Test
    fun aWordThatIsSwitchedOffIsWrittenAtTheStopAndNotSaid() {
        val pumpkin = Clip(WordId("pumpkin"), Language.WELSH)
        val written = compose.onNodeWithTag("$KIDS_WORD_TAG${pumpkin.key}", useUnmergedTree = true)
        games.showTheVoyage(Voyage(), settings = KidsSettings().leavingOut(pumpkin, out = true))
        written.assertDoesNotExist()
        open(Stop.PATCH)
        written.assertIsDisplayed()
        games.touch(KIDS_AGAIN_TAG)
        assertEquals("a word that is switched off was said", 0, timesSaid(pumpkin.word))
    }

    @Test
    fun aWordThatIsOnIsSaidAtTheStop() {
        games.showTheVoyage(Voyage())
        assertEquals(0, timesSaid(WordId("pumpkin")))
        open(Stop.PATCH)
        assertEquals(1, timesSaid(WordId("pumpkin")))
    }

    @Test
    fun theCakeIsBakedPaintedAndTravelsOn() {
        games.showTheVoyage(Voyage(train = Stop.BAKERY, luggage = Luggage(friends)))
        open(Stop.BAKERY)
        theMapIsGone()
        assertEquals(Cake(), games.voyage.luggage.cake)
        TestShots.take("kids-bakery-eggs")
        compose.onNodeWithTag("${KIDS_EGG_TAG}2").performTouchInput {
            swipe(center, center - Offset(width * 1f, height * 3f))
        }
        compose.waitForIdle()
        theseAreLeft(KIDS_EGG_TAG, listOf(0, 1))
        games.touch("${KIDS_EGG_TAG}1")
        theseAreLeft(KIDS_EGG_TAG, listOf(0))
        games.touch("${KIDS_EGG_TAG}0")
        assertEquals("each egg cracks", List(Baking.MOST_EGGS) { Noise.CRACK.sound }, games.voice.before)
        compose.onNodeWithTag(KIDS_BOWL_TAG).performTouchInput { stirs() }
        compose.waitForIdle()
        TestShots.take("kids-bakery-oven")
        assertEquals("the oven rings before anything is baked", 0, bells())
        games.touch(KIDS_TRAY_TAG)
        games.pass(ms = 3_000)
        games.touch("${KIDS_PAINT_TAG}blue")
        val icing = compose.onNodeWithTag(KIDS_ICING_TAG)
        val before = icing.blue()
        icing.performTouchInput {
            down(Offset(width * 0.35f, height * 0.5f))
            repeat(8) { moveBy(Offset(width * 0.03f, if (it % 2 == 0) 20f else -20f)) }
        }
        compose.waitForIdle()
        assertTrue("no icing under the finger while it moves", icing.blue() > before + A_LINE)
        icing.performTouchInput { up() }
        compose.waitForIdle()
        TestShots.take("kids-bakery-icing")
        games.touch(KIDS_GO_ON_TAG)
        repeat(3) { games.touch("$KIDS_TOPPING_TAG$it") }
        TestShots.take("kids-bakery-fruit")
        games.touch(KIDS_GO_ON_TAG)
        val candles = 0 until games.voyage.candles
        candles.forEach {
            games.touch("$KIDS_CANDLE_TAG$it")
            theseAreLeft(KIDS_CANDLE_TAG, (it + 1..candles.last).toList())
        }
        TestShots.take("kids-bakery-candles")
        assertEquals("the oven rings once in a whole baking", 1, bells())
        games.pass(ms = 3_000)
        theMapIsBack()
        val made = games.voyage.luggage.cake
        assertEquals(Stop.FLIGHT, games.voyage.train)
        assertEquals(listOf(WordId("blue")), made.lines.map(Line::colour))
        assertEquals(3, made.toppings.size)
        assertEquals(games.voyage.candles, made.candles)
    }

    @Test
    fun theOvenDoesNotRingForACakeThatIsTakenUpAgain() {
        games.showTheVoyage(Voyage(train = Stop.BAKERY, luggage = Luggage(friends, Cake(layers = 2))))
        open(Stop.BAKERY)
        assertEquals("the cake is asked for", 1, timesSaid(WordId("cake")))
        repeat(2) { games.touch(KIDS_GO_ON_TAG) }
        assertEquals("the candles are asked for", 1, timesSaid(WordId("candle")))
        assertEquals("the oven rang", 0, bells())
    }

    @Test
    fun whoeverLeavesTheBakeryFindsTheCakeAgain() {
        games.showTheVoyage(Voyage(train = Stop.BAKERY, luggage = Luggage(friends, cake.copy(candles = 0))))
        open(Stop.BAKERY)
        theMapIsGone()
        assertEquals(cake.toppings.size, games.voyage.luggage.cake.toppings.size)
        games.touch("${KIDS_TOPPING_TAG}4")
        games.touch(KIDS_HOME_TAG)
        theMapIsBack()
        assertEquals(cake.toppings.size + 1, games.voyage.luggage.cake.toppings.size)
        assertEquals(Stop.BAKERY, games.voyage.train)
    }

    @Test
    fun aStepThatNobodyDoesIsShownAndThenDoesItself() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        games.showTheVoyage(Voyage(train = Stop.BAKERY))
        compose.mainClock.advanceTimeBy(1_000)
        Breadcrumbs.clear()
        compose.onNodeWithTag("${KIDS_STOP_TAG}bakery").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals(emptyList<String>(), games.moods().filter { it.startsWith("Points") })
        compose.mainClock.advanceTimeBy(8_500)
        TestShots.take("kids-shown-once")
        assertTrue("Mango points at ${games.moods().last()}", games.moods().last().startsWith("Points(at=Dot(x=1.0"))
        compose.onNodeWithTag("${KIDS_EGG_TAG}0").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(20_000)
        compose.onNodeWithTag("${KIDS_EGG_TAG}0").assertDoesNotExist()
        compose.onNodeWithTag("${KIDS_EGG_TAG}1").assertIsDisplayed()
    }

    @Test
    fun thePlaneFliesByItself() = games.withAnimations(on = true) {
        games.showTheVoyage(packed, widthDp = 1280, heightDp = 800)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("${KIDS_STOP_TAG}flight").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(3_000)
        TestShots.take("kids-flight-1")
        compose.onNodeWithTag(KIDS_PLANE_TAG).assertIsDisplayed()
        theMapIsGone()
        assertEquals(Stop.FLIGHT, games.voyage.train)
        compose.mainClock.advanceTimeBy(6_000)
        TestShots.take("kids-flight-2")
        compose.mainClock.advanceTimeBy(12_000)
        TestShots.take("kids-flight-3")
        compose.mainClock.advanceTimeBy(8_000)
        theMapIsBack()
        assertEquals(Stop.PARTY, games.voyage.train)
        assertEquals(cake, games.voyage.luggage.cake)
    }

    @Test
    fun atThePartyTheCandlesAreCountedOutAndTheNextRideBegins() {
        games.showTheVoyage(packed.copy(train = Stop.PARTY), widthDp = 1280, heightDp = 800)
        open(Stop.PARTY)
        TestShots.take("kids-party-tablet")
        val numbers = listOf("one", "two", "three").map(::WordId)
        assertEquals("a number was said before a candle was out", listOf(0, 0, 0), numbers.map(::timesSaid))
        blowThemOut(cake.candles)
        TestShots.take("kids-party-dancing")
        assertEquals("the candles were not counted once each", listOf(1, 1, 1), numbers.map(::timesSaid))
        theMapIsGone()
        assertEquals(0, games.voyage.ride)
        assertEquals(null, games.voyage.lastCake)
        games.touch(KIDS_GO_ON_TAG)
        games.touch(KIDS_SCENE_TAG)
        theMapIsBack()
        assertEquals(1, games.voyage.ride)
        assertEquals(cake, games.voyage.lastCake)
        assertTrue(games.voyage.candles != cake.candles)
    }

    @Test
    fun mangoDancesUntilThePartyIsLeftWhateverIsSaid() {
        games.showTheVoyage(packed.copy(train = Stop.PARTY), widthDp = 1280, heightDp = 800)
        open(Stop.PARTY)
        Breadcrumbs.clear()
        blowThemOut(cake.candles)
        assertEquals("Dances", games.moods().last().substringBefore("("))
        listOf(games.clip("three"), null).forEach { word ->
            games.voice.saying.value = word
            compose.waitForIdle()
            assertEquals("after $word", "Dances", games.moods().last().substringBefore("("))
        }
        games.touch(KIDS_HOME_TAG)
        theMapIsBack()
        assertEquals("Rests", games.moods().last())
    }

    @Test
    fun atThePartyMangoPointsBackAtTheCandles() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        games.showTheVoyage(packed.copy(train = Stop.PARTY), widthDp = 1280, heightDp = 800)
        compose.mainClock.advanceTimeBy(1_000)
        Breadcrumbs.clear()
        compose.onNodeWithTag("${KIDS_STOP_TAG}party").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(6_000)
        theMapIsGone()
        assertEquals(emptyList<String>(), games.moods().filter { it.startsWith("Points") })
        compose.mainClock.advanceTimeBy(9_000)
        TestShots.take("kids-party-points")
        val points = games.moods().filter { it.startsWith("Points") }
        assertTrue("Mango points at $points", points.isNotEmpty() && points.all { "Dot(x=-1.0" in it })
        assertEquals("it does not point any more", points.last(), games.moods().last())
        compose.onNodeWithTag(KIDS_CANDLES_TAG).performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(500)
        assertEquals("it points on after the candle was blown out", "Rests", games.moods().last())
    }

    @Test
    fun whoeverPaintsForLongKeepsMangoAwake() = games.withAnimations(on = true) {
        val plain = Luggage(friends, Cake(layers = 2))
        compose.mainClock.autoAdvance = false
        games.showTheVoyage(Voyage(train = Stop.BAKERY, luggage = plain), widthDp = 1280, heightDp = 800)
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("${KIDS_STOP_TAG}bakery").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(3_000)
        Breadcrumbs.clear()
        fun paintsAfter(ms: Long): Boolean {
            compose.mainClock.advanceTimeBy(ms)
            compose.onNodeWithTag(KIDS_ICING_TAG).performTouchInput { click(Offset(width * 0.4f, height * 0.5f)) }
            compose.mainClock.advanceTimeByFrame()
            return "Surprised" in games.moods()
        }
        repeat(3) { assertFalse("it slept while the cake was painted", paintsAfter(ms = 35_000)) }
        assertTrue("a touch on the cake did not wake it", paintsAfter(ms = 70_000))
    }

    @Test
    fun thePartyOnAPhoneBothWaysUp() {
        games.showTheVoyage(packed.copy(train = Stop.PARTY), letters = 2f)
        open(Stop.PARTY)
        TestShots.take("kids-party")
        games.turn(widthDp = 800, heightDp = 360)
        compose.waitForIdle()
        TestShots.take("kids-party-sideways")
        repeat(Language.entries.size) {
            theLanguageStandsOnOneLine()
            games.touch(KIDS_LANGUAGE_TAG)
        }
    }

    private fun theLanguageStandsOnOneLine() {
        val name = hasAnyAncestor(hasTestTag(KIDS_LANGUAGE_TAG))
        assertEquals(1, compose.assertWordsShowWhole("the sign", name))
        val layouts = mutableListOf<TextLayoutResult>()
        val text = compose.onNode(name and hasTextLayout, useUnmergedTree = true).fetchSemanticsNode()
        text.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        assertEquals(layouts.single().layoutInput.text.text, 1, layouts.single().lineCount)
    }

    @Test
    fun theFirstStopsSideways() {
        games.showTheVoyage(Voyage(train = Stop.BAKERY), widthDp = 1280, heightDp = 800)
        open(Stop.PATCH)
        TestShots.take("kids-patch-tablet")
        games.touch(KIDS_HOME_TAG)
        open(Stop.BAKERY)
        TestShots.take("kids-bakery-tablet")
        games.turn(widthDp = 800, heightDp = 360)
        compose.waitForIdle()
        TestShots.take("kids-bakery-sideways")
    }

    @Test
    fun theFirstStopsInTheLargestLetters() {
        games.showTheVoyage(Voyage(train = Stop.BAKERY, luggage = Luggage(friends)), letters = 2f)
        TestShots.take("kids-map-large")
        open(Stop.PATCH)
        TestShots.take("kids-patch-large")
        games.touch(KIDS_HOME_TAG)
        open(Stop.BAKERY)
        TestShots.take("kids-bakery-large")
        games.turn(widthDp = 1280, heightDp = 800)
        compose.waitForIdle()
        TestShots.take("kids-bakery-tablet-large")
    }

    private fun theseAreLeft(tag: String, left: List<Int>) = repeat(MOST) { nth ->
        val one = compose.onNodeWithTag("$tag$nth")
        if (nth in left) one.assertIsDisplayed() else one.assertDoesNotExist()
    }

    private fun SemanticsNodeInteraction.blue(): Int {
        val seen = captureToImage().toPixelMap()
        return (0 until seen.height).sumOf { y -> (0 until seen.width).count { x -> seen[x, y] == KidsPaints[3] } }
    }

    private fun blowThemOut(many: Int) = repeat(many) {
        compose.onNodeWithTag(KIDS_CANDLES_TAG).performTouchInput { click(center) }
        compose.waitForIdle()
    }

    private fun TouchInjectionScope.stirs() {
        val middle = Offset(center.x, center.y * 0.9f)
        fun at(turn: Float) = (turn * 2 * PI.toFloat()).let { middle + Offset(cos(it), sin(it)) * (width * 0.3f) }
        down(at(0f))
        (1..STEPS).forEach { moveTo(at(it / STEPS.toFloat() * TURNS)) }
        up()
    }

    private companion object {
        const val STEPS = 60
        const val MOST = 5
        const val TURNS = 4f
        const val A_LINE = 500
    }
}
