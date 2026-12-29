package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.support.StandInScreenReader
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_CLOUD_TAG
import com.dewijones92.totum.ui.kids.KIDS_GO_ON_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_PLANE_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_WHALE_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class TheFlightIsSomethingToDoTest(private val wide: Int, private val high: Int) {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun takesOff() {
        games.showTheVoyage(stops.at(Stop.FLIGHT), widthDp = wide, heightDp = high)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("${KIDS_STOP_TAG}flight").performTouchInput { click() }
        games.until { games.stillThere(KIDS_PLANE_TAG) }
        assertTrue("the plane is not there", games.stillThere(KIDS_PLANE_TAG))
    }

    private fun screen() = compose.onAllNodes(isRoot()).onLast()

    private fun passing(): Map<String, Offset> =
        (games.shown(KIDS_WHALE_TAG) + games.shown(KIDS_CLOUD_TAG)).associate {
            it.config[SemanticsProperties.TestTag] to it.boundsInRoot.center
        }

    private fun underAButton(): List<String?> {
        val buttons = games.shown(KIDS_GO_ON_TAG) + games.shown(KIDS_HOME_TAG)
        return (games.shown(KIDS_WHALE_TAG) + games.shown(KIDS_CLOUD_TAG))
            .filter { thing -> buttons.any { it.boundsInRoot.overlaps(thing.boundsInRoot) } }
            .map { it.config[SemanticsProperties.TestTag] }
    }

    private fun answers(at: Offset): Boolean {
        val before = games.voice.said.size + games.voice.squeaks
        screen().performTouchInput { click(at) }
        games.pass(A_TOUCH_MS)
        return games.voice.said.size + games.voice.squeaks > before
    }

    private fun upright(): Float = games.shown(KIDS_PLANE_TAG).single().layoutInfo.coordinates.let {
        it.localToRoot(Offset(0f, 1f)).y - it.localToRoot(Offset.Zero).y
    }

    private fun isOnTheScreen(at: Offset) = screen().fetchSemanticsNode().size.let {
        at.x > 0 && at.x < it.width && at.y > 0 && at.y < it.height
    }

    @Test
    fun inEverySecondThePlaneAnswersATouch() = games.withAnimations(on = true) {
        takesOff()
        val silent = (1..SECONDS).filterNot { second ->
            val plane = games.shown(KIDS_PLANE_TAG).single().boundsInRoot.center
            answers(plane).also { games.pass(A_SECOND_MS - A_TOUCH_MS) }
        }
        assertEquals("the plane does not answer in these seconds", emptyList<Int>(), silent)
    }

    @Test
    fun aTouchTurnsThePlaneUpsideDownAndRoundAgain() = games.withAnimations(on = true) {
        takesOff()
        games.pass(2 * A_SECOND_MS)
        assertTrue("it does not fly upright before a touch", upright() > CLEARLY)
        assertTrue("it does not answer", answers(games.shown(KIDS_PLANE_TAG).single().boundsInRoot.center))
        val turned = (1..LOOKS).firstOrNull {
            games.pass(A_TOUCH_MS / 2)
            upright() < -CLEARLY
        }
        assertTrue("it never turns upside down", turned != null)
        TestShots.take("kids-flight-loop-$wide")
        games.pass(2 * A_SECOND_MS)
        assertTrue("it does not come round again", upright() > CLEARLY)
    }

    @Test
    fun everyWhaleAndCloudCanBeTouchedForFourSecondsAndNoButtonLiesOverIt() = games.withAnimations(on = true) {
        takesOff()
        val touched = mutableMapOf<String, Int>()
        repeat(2 * SECONDS - 1) {
            assertEquals("under a button", emptyList<String?>(), underAButton())
            val things = passing().filterValues(::isOnTheScreen)
            things.forEach { (tag, at) ->
                val said = games.voice.said.size
                val squeaks = games.voice.squeaks
                answers(at)
                val answered = if (tag.startsWith(KIDS_WHALE_TAG)) {
                    games.voice.said.drop(said).flatten().any { it.word.value == "whale" }
                } else {
                    games.voice.squeaks > squeaks
                }
                if (answered) touched[tag] = (touched[tag] ?: 0) + 1
                if (touched[tag] == IN_THE_MIDDLE) TestShots.take("kids-flight-$tag-$wide")
            }
            games.pass(A_SECOND_MS / 2 - A_TOUCH_MS * things.size)
        }
        assertEquals("not everything came by: $touched", THINGS, touched.size)
        assertTrue("touched every half second: $touched", touched.values.all { it >= FOUR_SECONDS })
    }

    @Test
    fun theWayOnComesHalfwayAndTheWayHomeIsAlwaysThere() = games.withAnimations(on = true) {
        takesOff()
        val without = (1..SECONDS).filter { second ->
            assertTrue("no way home in second $second", games.stillThere(KIDS_HOME_TAG))
            games.stillThere(KIDS_GO_ON_TAG).also { games.pass(A_SECOND_MS) }.not()
        }
        assertEquals("seconds without the way on", (1..without.size).toList(), without)
        assertTrue("it came after ${without.size} seconds", without.size in SECONDS / 2 - 1..SECONDS / 2 + 1)
    }

    @Test
    fun aScreenReaderHasTheWayOnFromTheStart() = StandInScreenReader.whileOn {
        takesOff()
        assertTrue("no way on at the start", games.stillThere(KIDS_GO_ON_TAG))
    }

    @Test
    fun withAnimationsOffTheFlightStandsStillWhereSomethingIsAndEndsByItself() = games.withAnimations(on = false) {
        takesOff()
        assertFalse("the way on is there at once", games.stillThere(KIDS_GO_ON_TAG))
        val seen = mutableSetOf<String>()
        repeat(SECONDS - 1) {
            val things = passing()
            assertEquals("not one thing in the middle: $things", 1, things.size)
            seen += things.keys
            assertTrue("${things.keys} does not answer", answers(things.values.single()))
            games.pass(A_SECOND_MS - A_TOUCH_MS)
        }
        assertEquals("seen: $seen", THINGS, seen.size)
        games.until { !games.stillThere(KIDS_PLANE_TAG) }
        assertEquals("the flight does not end by itself", Stop.PARTY, games.voyage.train)
    }

    companion object {
        private const val A_TOUCH_MS = 100L
        private const val A_SECOND_MS = 1_000L
        private const val SECONDS = 22
        private const val LOOKS = 30
        private const val CLEARLY = 0.5f
        private const val THINGS = 5
        private const val IN_THE_MIDDLE = 5
        private const val FOUR_SECONDS = 8

        @JvmStatic
        @Parameterized.Parameters(name = "{0}x{1}")
        fun screens() = listOf(arrayOf(1280, 800), arrayOf(360, 800), arrayOf(800, 360))
    }
}
