package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_ALBUM_TAG
import com.dewijones92.totum.ui.kids.KIDS_DONE_TAG
import com.dewijones92.totum.ui.kids.KIDS_HAND_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_ICING_TAG
import com.dewijones92.totum.ui.kids.KIDS_KEPT_TAG
import com.dewijones92.totum.ui.kids.KIDS_LESSON_TAG
import com.dewijones92.totum.ui.kids.KIDS_MAP_TAG
import com.dewijones92.totum.ui.kids.KIDS_NOT_YET_TAG
import com.dewijones92.totum.ui.kids.KIDS_SCENE_TAG
import com.dewijones92.totum.ui.kids.KIDS_SHOW_AGAIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_SKY_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_TO_THE_ALBUM_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORLD_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TheStoryTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    @After
    fun tidy() {
        compose.mainClock.autoAdvance = true
    }

    private fun many(tag: String) = compose.onAllNodes(
        SemanticsMatcher("is a $tag") {
            it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(tag) == true
        },
        useUnmergedTree = true,
    ).fetchSemanticsNodes().size

    private fun lesson(nth: Int) = compose.onNodeWithTag("$KIDS_LESSON_TAG$nth")

    private fun aBreath() = games.pass(ms = 2_600)

    private fun wipe(at: Offset) = compose.onNodeWithTag(KIDS_SKY_TAG).performTouchInput {
        down(Offset(width * (at.x - 0.12f), height * at.y))
        repeat(4) { nth ->
            repeat(6) { moveBy(Offset(width * 0.04f * if (nth % 2 == 0) 1f else -1f, 0f)) }
        }
        up()
    }

    private fun theLessons(shots: String? = null) {
        fun shot(name: String) = shots?.let { TestShots.take("kids-lesson-$name$it") }
        lesson(0).assertIsDisplayed()
        shot("1-flowers")
        repeat(3) { games.touch("$KIDS_LESSON_TAG$it") }
        shot("1-flowers-open")
        aBreath()
        assertEquals(Lesson.CLOUDS, games.voyage.lesson)
        shot("2-clouds")
        listOf(Offset(0.5f, 0.2f), Offset(0.22f, 0.36f)).forEach(::wipe)
        compose.waitForIdle()
        shot("2-clouds-going")
        lesson(2).performSemanticsAction(SemanticsActions.OnClick)
        aBreath()
        assertEquals(Lesson.COLOUR, games.voyage.lesson)
        games.touch("${KIDS_LESSON_TAG}0")
        shot("3-colour")
        games.touch("${KIDS_LESSON_TAG}1")
        aBreath()
        assertEquals(Lesson.WORD, games.voyage.lesson)
        shot("4-word")
        val asked = FirstSteps.WORDS.indexOfFirst { it.word == games.voice.said.flatten().last().word }
        games.touch("$KIDS_LESSON_TAG${1 - asked}")
        assertEquals("a word that was not asked for ends nothing", Lesson.WORD, games.voyage.lesson)
        games.touch("$KIDS_LESSON_TAG$asked")
        if (asked == 0) games.touch("${KIDS_LESSON_TAG}1")
        aBreath()
        assertNull(games.voyage.lesson)
    }

    private fun theMapIsThere() = compose.onNodeWithTag(KIDS_MAP_TAG).assertIsDisplayed()

    @Test
    fun theWholeStoryIsPlayedFromTheVeryFirstStartToTheFinaleAndANewRideBegins() {
        games.known = 0
        games.showTheVoyage(Voyage(), widthDp = 1280, heightDp = 800, fromTheVeryStart = true)
        assertEquals("the map comes before the first steps", 0, many(KIDS_MAP_TAG))
        theLessons(shots = "-tablet")
        theMapIsThere()
        TestShots.take("kids-story-map-first")

        games.touch("${KIDS_STOP_TAG}patch")
        compose.onNodeWithTag(KIDS_SCENE_TAG).assertIsDisplayed()
        TestShots.take("kids-story-opens-tablet")
        games.touch(KIDS_SCENE_TAG)
        stops.play(Stop.PATCH)
        theMapIsThere()
        assertEquals(1, many(KIDS_DONE_TAG))

        games.touch("${KIDS_STOP_TAG}bakery")
        assertEquals("a chapter opens once", 0, many(KIDS_SCENE_TAG))
        stops.play(Stop.BAKERY)
        theMapIsThere()
        games.touch("${KIDS_STOP_TAG}flight")
        stops.play(Stop.FLIGHT)
        theMapIsThere()
        assertEquals(0.75f, games.voyage.coloured(Chapter.BIRTHDAY))
        TestShots.take("kids-story-map-nearly")

        games.touch("${KIDS_STOP_TAG}party")
        stops.play(Stop.PARTY)
        compose.onNodeWithTag(KIDS_SCENE_TAG).assertIsDisplayed()
        TestShots.take("kids-story-closes-tablet")
        games.pass(ms = 6_000)
        theMapIsThere()
        assertEquals("the colour stays", 1f, games.voyage.coloured(Chapter.BIRTHDAY))
        assertEquals("the next world waits", Stop.DIG, games.voyage.train)
        TestShots.take("kids-story-map-valley")
        val played = setOf(Act.MAP, Act.DRIVE, Act.LOAD, Act.EGGS, Act.STIR, Act.OVEN, Act.CANDLES, Act.BLOW)
        assertTrue("not all of it counts as known: ${games.did}", games.did.containsAll(played))

        Chapter.entries.drop(1).forEach { chapter ->
            chapter.stops.forEach { stop ->
                games.touch("$KIDS_STOP_TAG${stop.name.lowercase()}")
                if (stop.beginsItsChapter) games.touch(KIDS_SCENE_TAG)
                stops.play(stop)
                if (stop.endsItsChapter) {
                    TestShots.take("kids-story-closes-${chapter.name.lowercase()}-tablet")
                    games.touch(KIDS_SCENE_TAG)
                }
                theMapIsThere()
                assertTrue("$stop is not done", stop in games.voyage.stickers)
            }
            assertEquals(1f, games.voyage.coloured(chapter))
        }
        assertEquals("a new ride begins", 1, games.voyage.ride)
        assertEquals(Stop.PATCH, games.voyage.train)
        val later = Act.entries.filter { it in Act.DIG..Act.LIGHT }
        assertTrue("not all of it counts as known: ${games.did}", games.did.containsAll(later))
        TestShots.take("kids-story-map-second-ride")

        games.touch(KIDS_TO_THE_ALBUM_TAG)
        assertEquals(8, many(KIDS_KEPT_TAG))
        TestShots.take("kids-story-album-tablet")
        Chapter.entries.drop(1).forEach { chapter ->
            games.touch("$KIDS_WORLD_TAG${chapter.name.lowercase()}")
            assertEquals("something is missing in $chapter", 0, many(KIDS_NOT_YET_TAG))
            TestShots.take("kids-story-album-${chapter.name.lowercase()}")
        }
    }

    @Test
    fun theFirstStepsOnAPhone() {
        games.known = 0
        games.showTheVoyage(Voyage(), letters = 2f, fromTheVeryStart = true)
        theLessons(shots = "")
        theMapIsThere()
    }

    @Test
    fun whoeverLeavesTheFirstStepsFindsTheMapAndTheStepAgainNextTime() {
        games.showTheVoyage(Voyage(lesson = Lesson.COLOUR), widthDp = 800, heightDp = 360, fromTheVeryStart = true)
        TestShots.take("kids-lesson-3-colour-sideways")
        games.touch(KIDS_HOME_TAG)
        theMapIsThere()
        assertEquals(Lesson.COLOUR, games.voyage.lesson)
    }

    @Test
    fun mangoDoesTheFirstOneAndThenItIsTheChildsTurn() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        games.showTheVoyage(Voyage(), fromTheVeryStart = true)
        compose.mainClock.advanceTimeBy(2_200)
        compose.onNodeWithTag(KIDS_HAND_TAG, useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("kids-lesson-hand")
        assertEquals("it is done before it is shown", emptyList<List<Clip>>(), games.voice.said)
        compose.mainClock.advanceTimeBy(2_500)
        assertEquals("butterfly", games.voice.said.flatten().single().word.value)
        compose.mainClock.advanceTimeBy(6_000)
        assertEquals("the rest is the child's", 1, games.voice.before.size)
        assertEquals("Mango asks for the next one", "bee", games.voice.said.last().single().word.value)
    }

    @Test
    fun aKnownThingIsShownOnlyWhenAsked() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        games.show(games.listening, widthDp = 1280, heightDp = 800)
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals("somebody who knows it is told what to do", 0, many(KIDS_HAND_TAG))
        compose.onNodeWithTag(KIDS_SHOW_AGAIN_TAG).performTouchInput { click() }
        compose.mainClock.advanceTimeBy(600)
        assertEquals("nothing is shown to somebody who asks", 1, many(KIDS_HAND_TAG))
        TestShots.take("kids-shown-again-tablet")
        compose.mainClock.advanceTimeBy(3_000)
        assertEquals("the hand stays for good", 0, many(KIDS_HAND_TAG))
    }

    @Test
    fun askingTwiceShowsOnePartnerAndNotTheNext() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        val pairs = listOf("dog", "train", "dog", "train").map(games::picture)
        games.show(PairsRound(Language.WELSH, pairs), widthDp = 1280, heightDp = 800)
        repeat(2) {
            compose.mainClock.advanceTimeBy(500)
            compose.onNodeWithTag(KIDS_SHOW_AGAIN_TAG).performTouchInput { click() }
        }
        games.tap(0)
        compose.mainClock.advanceTimeBy(9_000)
        assertEquals("the partner is kept from somebody who asked twice", 1, many(KIDS_HAND_TAG))
        games.tap(2)
        compose.mainClock.advanceTimeBy(500)
        games.tap(1)
        compose.mainClock.advanceTimeBy(9_000)
        assertEquals("the next partner is given away too", 0, many(KIDS_HAND_TAG))
    }

    @Test
    fun whoeverIcesAlreadyIsLeftAloneAndIsShownWhenAsked() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        val baked = Luggage(cake = Cake(layers = 2))
        games.showTheVoyage(Voyage(train = Stop.BAKERY, luggage = baked), widthDp = 1280, heightDp = 800)
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithTag("${KIDS_STOP_TAG}bakery").performTouchInput { click() }
        compose.mainClock.advanceTimeBy(3_000)
        aStrokeOfIcing()
        compose.mainClock.advanceTimeBy(9_000)
        assertEquals("a child who paints is told how", 0, many(KIDS_HAND_TAG))
        compose.onNodeWithTag(KIDS_SHOW_AGAIN_TAG).performTouchInput { click() }
        compose.mainClock.advanceTimeBy(600)
        assertEquals("nothing is shown to somebody who asks", 1, many(KIDS_HAND_TAG))
        aStrokeOfIcing()
        compose.mainClock.advanceTimeBy(600)
        assertEquals("the hand comes back over a child who does what it showed", 0, many(KIDS_HAND_TAG))
        compose.onNodeWithTag(KIDS_SHOW_AGAIN_TAG).performTouchInput { click() }
        compose.mainClock.advanceTimeBy(600)
        assertEquals("a second question is not answered", 1, many(KIDS_HAND_TAG))
        compose.mainClock.advanceTimeBy(4_000)
        assertEquals("the hand stays for good", 0, many(KIDS_HAND_TAG))
    }

    private fun aStrokeOfIcing() = compose.onNodeWithTag(KIDS_ICING_TAG).performTouchInput {
        down(center)
        repeat(6) { moveBy(Offset(width * 0.02f, 0f)) }
        up()
    }

    @Test
    fun theFirstTimeAGameIsMetTheHandComesSoon() = games.withAnimations(on = true) {
        compose.mainClock.autoAdvance = false
        games.known = 0
        games.show(games.finding)
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals(1, many(KIDS_HAND_TAG))
        TestShots.take("kids-first-find")
    }

    @Test
    fun theAlbumShowsWhatWasMetAndSaysItsWord() {
        val some = Voyage().finished(Stop.PATCH, Luggage())
        games.showTheVoyage(some, letters = 2f)
        games.touch(KIDS_TO_THE_ALBUM_TAG)
        compose.onNodeWithTag(KIDS_ALBUM_TAG).assertIsDisplayed()
        assertEquals(3, many(KIDS_KEPT_TAG))
        assertEquals(9, many(KIDS_NOT_YET_TAG))
        assertEquals("a sign that shows nothing", 0, many(KIDS_SHOW_AGAIN_TAG))
        TestShots.take("kids-album")
        games.touch("${KIDS_KEPT_TAG}0")
        assertEquals("hen", games.voice.said.last().single().word.value)
        games.turn(widthDp = 800, heightDp = 360)
        compose.waitForIdle()
        TestShots.take("kids-album-sideways")
        games.touch(KIDS_HOME_TAG)
        theMapIsThere()
    }

    @Test
    fun theScenesOnAPhone() {
        val cake = Cake(layers = 2, candles = 1)
        games.showTheVoyage(Voyage(lesson = null, luggage = Luggage(cake = cake)), fromTheVeryStart = true)
        games.touch("${KIDS_STOP_TAG}patch")
        TestShots.take("kids-story-opens")
        games.touch(KIDS_SCENE_TAG)
        assertEquals(setOf(Chapter.BIRTHDAY), games.voyage.told)
    }

    @Test
    fun theEndOfTheBirthdayOnAPhone() {
        val packed = Voyage(train = Stop.PARTY, luggage = Luggage(cake = Cake(layers = 2, candles = 1)))
        games.showTheVoyage(packed.copy(stickers = Stop.entries.toSet() - Stop.PARTY))
        games.touch("${KIDS_STOP_TAG}party")
        stops.play(Stop.PARTY)
        TestShots.take("kids-story-closes")
        games.touch(KIDS_SCENE_TAG)
        theMapIsThere()
    }
}
