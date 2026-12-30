package com.dewijones92.totum.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kids.mango.Wardrobe
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.UNLOCK_ICON_TAG
import com.dewijones92.totum.ui.common.UNLOCK_STAYS_MS
import com.dewijones92.totum.ui.common.UNLOCK_WORDS_TAG
import com.dewijones92.totum.ui.kids.KIDS_AGAIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_BOX_TAG
import com.dewijones92.totum.ui.kids.KIDS_CARD_TAG
import com.dewijones92.totum.ui.kids.KIDS_DRIVER_TAG
import com.dewijones92.totum.ui.kids.KIDS_EGG_TAG
import com.dewijones92.totum.ui.kids.KIDS_FLAG_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_LANGUAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_MANGO_TAG
import com.dewijones92.totum.ui.kids.KIDS_STAGE_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_THING_TAG
import com.dewijones92.totum.ui.kids.KIDS_TO_THE_ALBUM_TAG
import com.dewijones92.totum.ui.kids.KIDS_TO_THE_MAP_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORD_TAG
import com.dewijones92.totum.ui.kids.KidsCornerStage
import com.dewijones92.totum.ui.kids.WAY_OUT_STAYS_MS
import com.dewijones92.totum.ui.kids.Weather
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TheWayOutOfTheGamesTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)

    @After
    fun tidy() {
        compose.mainClock.autoAdvance = true
    }

    private fun stage() = compose.onNodeWithTag(KIDS_STAGE_TAG)
    private fun icon() = compose.onNodeWithTag(UNLOCK_ICON_TAG)
    private fun words() = compose.onNodeWithTag(UNLOCK_WORDS_TAG, useUnmergedTree = true)

    private fun after(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun touch(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun language() = compose.onAllNodes(tagged(KIDS_WORD_TAG), useUnmergedTree = true)
        .fetchSemanticsNodes().first()
        .config[SemanticsProperties.TestTag].removePrefix(KIDS_WORD_TAG).substringBefore('/')

    /** The language and every card with its word, and all that was said so far: every answer says something. */
    private fun theRound(): Pair<List<Any?>, List<List<Clip>>> {
        val cards = compose.onAllNodes(tagged(KIDS_CARD_TAG)).fetchSemanticsNodes().map { card ->
            card.config[SemanticsProperties.TestTag] to card.config.getOrNull(SemanticsProperties.ContentDescription)
        }
        assertTrue("there is no card to look at", cards.isNotEmpty())
        return listOf(language(), cards) to games.voice.said.toList()
    }

    private fun touchBesideThePictures() {
        stage().performTouchInput {
            down(Offset(1f, height * 0.5f))
            up()
        }
        after(ms = 500)
    }

    private fun tagged(vararg kinds: String) = SemanticsMatcher("is one of ${kinds.toList()}") { node ->
        val tag = node.config.getOrNull(SemanticsProperties.TestTag)
        tag != null && kinds.any(tag::startsWith)
    }

    private fun lockedSideways(): KidLock {
        val container = FakeAppContainer()
        container.kidsCorner.pastTheLessons()
        compose.setContent {
            val pxPerDp = LocalWindowInfo.current.containerSize.width / 800f
            CompositionLocalProvider(LocalDensity provides Density(pxPerDp)) {
                TotumTheme(darkTheme = false) {
                    Box(Modifier.size(800.dp, 360.dp)) { KidsCornerStage(container.kidsCorner, container.kidLock) }
                }
            }
        }
        compose.runOnIdle { container.kidsCorner.start("test") }
        touch("${KIDS_STOP_TAG}games")
        games.tap(0)
        assertTrue("the games are not locked", container.kidLock.locked.value)
        return container.kidLock
    }

    @Test
    fun aTouchPlaysOnAndBringsTheIconAndAHoldOnItOnlyUnlocks() {
        val lock = lockedSideways()
        icon().assertIsDisplayed()
        words().assertDoesNotExist()
        val before = language()
        touch(KIDS_LANGUAGE_TAG)
        val after = language()
        assertNotEquals("the tap did not reach the sign", before, after)

        icon().performTouchInput { down(center) }
        after(ms = 3_500)
        assertFalse("the hold did not unlock", lock.locked.value)
        icon().performTouchInput { up() }
        compose.waitForIdle()
        assertEquals("the hold changed the language too", after, language())
    }

    @Test
    fun aHoldOnTheIconAnswersNoCardAndLeavesTheRoundWhereItIs() {
        games.notPinned = true
        games.show(games.finding, 800, 360)
        touchBesideThePictures()
        val before = theRound()

        icon().performTouchInput { down(center) }
        after(ms = 3_500)
        assertEquals("the hold did not unlock", 1, games.unlocks)
        icon().performTouchInput { up() }
        after(KidsGamesShown.ROUND_ENDS_MS)
        val held = theRound()
        assertEquals("the hold changed the cards or the language too", before.first, held.first)
        val since = held.second.drop(before.second.size).flatten().map { it.word.value }
        assertEquals("more than Mango's question was heard", emptyList<String>(), since.filter { it != "train" })

        games.tap(0)
        after(KidsGamesShown.ROUND_ENDS_MS)
        val answered = theRound()
        assertNotEquals("an answer is not seen in the cards", held.first, answered.first)
        assertNotEquals("an answer is not heard", held.second, answered.second)
    }

    @Test
    fun aTapOnTheIconSaysToHoldItForAWhileAndUnlocksNothing() {
        val lock = lockedSideways()
        touch(UNLOCK_ICON_TAG)
        val keepHolding = InstrumentationRegistry.getInstrumentation().targetContext
            .getString(R.string.unlock_keep_holding)
        words().assertTextEquals(keepHolding)
        assertTrue("a tap unlocked", lock.locked.value)
        after(UNLOCK_STAYS_MS + 500)
        words().assertDoesNotExist()
        icon().assertIsDisplayed()
    }

    @Test
    fun theIconGoesAfterAWhileWithoutATouchAndTheNextTouchOnlyBringsItBack() {
        val lock = lockedSideways()
        val place = icon().fetchSemanticsNode().boundsInRoot.center
        after(WAY_OUT_STAYS_MS - 2_000)
        icon().assertIsDisplayed()
        after(FADED_AWAY_MS)
        icon().assertDoesNotExist()

        stage().performTouchInput { down(place) }
        after(ms = 3_500)
        icon().assertIsDisplayed()
        assertTrue("the touch that brought the icon up was a hold on it", lock.locked.value)
        stage().performTouchInput { up() }
    }

    @Test
    fun aHandThatRestsOnThePicturesDoesNotKeepAGrownUpIn() {
        val lock = lockedSideways()
        val place = icon().fetchSemanticsNode().boundsInRoot.center
        stage().performTouchInput {
            down(0, Offset(width * 0.5f, height * 0.4f))
            down(1, Offset(width * 0.5f, height * 0.5f))
        }
        compose.mainClock.advanceTimeBy(500)
        compose.mainClock.autoAdvance = false
        stage().performTouchInput { down(2, place) }
        compose.mainClock.advanceTimeBy(1_500)
        assertTrue("half a hold unlocked", lock.locked.value)
        TestShots.take("kids-way-out-resting-hand", withoutToasts = true)
        compose.mainClock.advanceTimeBy(2_000)
        assertFalse("the hold did not unlock", lock.locked.value)
        stage().performTouchInput {
            up(2)
            up(1)
            up(0)
        }
    }

    @Test
    fun pinnedByAndroidThereIsNoIcon() {
        val lock = lockedSideways()
        compose.runOnIdle { lock.systemPinned(true, "test") }
        touch(KIDS_LANGUAGE_TAG)
        icon().assertDoesNotExist()
    }

    @Test
    fun byDayOnAPhone() = shownFree("day", games.listening, 360, 800)

    @Test
    fun byNightOnAPhone() = shownFree("night", games.listening, 360, 800, dark = true, weather = Weather.EVENING)

    @Test
    fun inTheSnowOnAPhoneHeldSideways() = shownFree("snow", games.listening, 800, 360, weather = Weather.SNOW)

    @Test
    fun onTheFirstScreenWithADriver() = shownFree("first-screen", null, 360, 800)

    @Test
    fun onTheFirstScreenHeldSidewaysWithADriver() = shownFree("first-screen-sideways", null, 800, 360)

    @Test
    fun onATabletHeldSideways() = shownFree("tablet", games.finding, 1280, 800)

    @Test
    fun onAWindowThatIsWideOnlyWithoutTheBarAtItsTop() = shownFree("nearly-square", games.finding, 1000, 1010)

    @Test
    fun onTheJourneyWithAPhone() = theJourneyIsFree("phone", 360, 800)

    @Test
    fun onTheJourneyWithAPhoneHeldSideways() = theJourneyIsFree("sideways", 800, 360)

    @Test
    fun onTheJourneyWithASmallPhoneHeldSideways() = theJourneyIsFree("small-sideways", 640, 360)

    @Test
    fun onTheJourneyWithATablet() = theJourneyIsFree("tablet", 1280, 800)

    @Test
    fun theWordsInTheLargestLetters() {
        shownFree("largest-letters", games.listening, 360, 800, letters = 2f)
        theWordsStandBesideTheIcon("largest-letters")
    }

    @Test
    fun theWordsInTheLargestLettersHeldSideways() {
        shownFree("largest-letters-sideways", games.listening, 800, 360, letters = 2f)
        theWordsStandBesideTheIcon("largest-letters-sideways")
    }

    private fun theWordsStandBesideTheIcon(name: String) {
        touch(UNLOCK_ICON_TAG)
        val words = words().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertFalse("the words lie over the icon", words.overlaps(icon().fetchSemanticsNode().boundsInRoot))
        val home = compose.onNodeWithTag(KIDS_HOME_TAG).fetchSemanticsNode().boundsInRoot
        assertFalse("the words lie over the way back to the games", words.overlaps(home))
        TestShots.take("kids-way-out-$name-words", withoutToasts = true)
    }

    private fun shownFree(
        name: String,
        first: Round?,
        widthDp: Int,
        heightDp: Int,
        letters: Float = 1f,
        dark: Boolean = false,
        weather: Weather = Weather.SUN,
    ) {
        games.notPinned = true
        games.show(first, widthDp, heightDp, letters, dark, weather, aDriver())
        theIconIsFree(name)
    }

    private fun theJourneyIsFree(name: String, widthDp: Int, heightDp: Int) {
        games.notPinned = true
        val aCap = Wardrobe().after(Stop.PATCH)
        games.showTheVoyage(Voyage(train = Stop.BAKERY, wardrobe = aCap), widthDp, heightDp, driver = aDriver())
        theIconIsFree("map-$name")
        assertEquals(emptyList<String>(), games.flagsOverPlaces())
        touch(KIDS_BOX_TAG)
        theIconIsFree("box-$name")
        touch(KIDS_HOME_TAG)
        touch("${KIDS_STOP_TAG}bakery")
        theIconIsFree("stop-$name")
        touch(KIDS_HOME_TAG)
        touch("${KIDS_STOP_TAG}games")
        theIconIsFree("games-$name")
        compose.onNodeWithTag(KIDS_TO_THE_MAP_TAG).assertIsDisplayed()
    }

    private fun placesOf(which: SemanticsMatcher) = compose.onAllNodes(which).fetchSemanticsNodes().associate {
        it.config[SemanticsProperties.TestTag] to it.boundsInRoot
    }

    private fun theIconIsFree(name: String) {
        touchBesideThePictures()
        val icon = icon().assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val others = tagged(KIDS_CARD_TAG, KIDS_DRIVER_TAG, KIDS_FLAG_TAG, KIDS_HOME_TAG, KIDS_LANGUAGE_TAG) or
            tagged(KIDS_STOP_TAG, KIDS_TO_THE_MAP_TAG, KIDS_EGG_TAG, KIDS_AGAIN_TAG) or
            tagged(KIDS_BOX_TAG, KIDS_MANGO_TAG, KIDS_THING_TAG, KIDS_TO_THE_ALBUM_TAG)
        val under = placesOf(others)
        assertTrue("nothing to compare with", under.isNotEmpty())
        val covered = under.filterValues(icon.deflate(A_PIXEL)::overlaps)
        assertEquals("the icon $icon lies over these", emptyMap<String, Rect>(), covered)
        TestShots.take("kids-way-out-$name", withoutToasts = true)
    }

    private companion object {
        const val FADED_AWAY_MS = 5_000L
        const val A_PIXEL = 1.01f
    }
}
