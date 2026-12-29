package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_BLOCK_TAG
import com.dewijones92.totum.ui.kids.KIDS_BOAT_TAG
import com.dewijones92.totum.ui.kids.KIDS_BONE_TAG
import com.dewijones92.totum.ui.kids.KIDS_BOWL_TAG
import com.dewijones92.totum.ui.kids.KIDS_EGG_TAG
import com.dewijones92.totum.ui.kids.KIDS_FISH_TAG
import com.dewijones92.totum.ui.kids.KIDS_FOOD_TAG
import com.dewijones92.totum.ui.kids.KIDS_FRUIT_TAG
import com.dewijones92.totum.ui.kids.KIDS_GLOW_TAG
import com.dewijones92.totum.ui.kids.KIDS_GOAL_TAG
import com.dewijones92.totum.ui.kids.KIDS_HELP_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_POT_TAG
import com.dewijones92.totum.ui.kids.KIDS_SEAT_TAG
import com.dewijones92.totum.ui.kids.KIDS_SHAPE_TAG
import com.dewijones92.totum.ui.kids.KIDS_WALL_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORLD_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class HalfwayIsFarEnoughTest(
    private val wide: Int,
    private val high: Int,
    private val goOn: Set<Stop>,
    private val size: Step,
) {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun middlesOf(tag: String): Map<String, Offset> = games.shown(tag, inside = true).associate {
        it.config[SemanticsProperties.TestTag] to it.boundsInRoot.center
    }

    private fun theOneAskedFor(tag: String): Pair<Offset, Offset> {
        games.until { games.stillThere(KIDS_GOAL_TAG) }
        val ring = middlesOf(KIDS_GLOW_TAG).values.single()
        val piece = middlesOf(tag).values.minBy { (it - ring).getDistance() }
        return piece to middlesOf(KIDS_GOAL_TAG).values.single()
    }

    private fun carried(from: Offset, to: Offset) {
        hearsNothingYet()
        letsGo(from, to)
        games.pass(ms = LANDS_MS)
    }

    private fun hearsNothingYet() {
        games.voice.said.clear()
        games.voice.before.clear()
    }

    private fun letsGo(from: Offset, to: Offset, steps: Int = STEPS) {
        compose.onAllNodes(isRoot()).onLast().performTouchInput {
            val way = to - from
            val finger = way * (1f + viewConfiguration.touchSlop / way.getDistance())
            down(from)
            (1..steps).forEach { moveTo(from + finger * (it / steps.toFloat())) }
            up()
        }
    }

    private fun nudged() = games.voice.before.any { it.contentEquals(Noise.NUDGE.sound) }

    private fun wrongAt(stop: Stop): String? {
        val (piece, goal) = theOneAskedFor(PIECES.getValue(stop))
        val misses = games.misses
        carried(piece, piece + (goal - piece) * HALFWAY)
        val went = games.voice.said.isNotEmpty()
        return when {
            nudged() || games.misses > misses -> "$stop: halfway to the right place counts as wrong"
            !went && stop in goOn -> "$stop: does not go on by itself"
            else -> null
        }
    }

    private fun setsOut() {
        games.known = 0
        games.progress = Progress().resize(Movement.DRAG, size, games.settings.languages)
        val everything = Voyage(train = Stop.FIREWORKS, stickers = Stop.entries.toSet(), candles = 1)
        games.showTheVoyage(everything, widthDp = wide, heightDp = high)
    }

    private fun comesTo(chapter: Chapter) {
        if (chapter != Chapter.FESTIVAL) games.touch("$KIDS_WORLD_TAG${chapter.name.lowercase()}")
    }

    private fun isAt(stop: Stop): Pair<Offset, Offset> {
        setsOut()
        Chapter.entries.reversed().takeWhile { it >= stop.chapter }.forEach(::comesTo)
        stops.open(stop)
        return theOneAskedFor(PIECES.getValue(stop))
    }

    private fun oneRightAfterTheOther(pieces: List<String>, tag: String, goal: Offset) {
        letsGoOneByOne(pieces, tag, goal, last = HALFWAY)
        games.pass(ms = 2 * LANDS_MS)
    }

    private fun letsGoOneByOne(pieces: List<String>, tag: String, goal: Offset, last: Float) {
        val at = pieces.map(middlesOf(tag)::getValue)
        compose.mainClock.autoAdvance = false
        hearsNothingYet()
        at.forEachIndexed { nth, from ->
            letsGo(from, from + (goal - from) * (if (nth == at.lastIndex) last else HALFWAY), steps = 4)
        }
    }

    private fun isNotTakenAt(stop: Stop): String? {
        val (piece, goal) = theOneAskedFor(PIECES.getValue(stop))
        val misses = games.misses
        carried(piece, goal)
        val taken = games.voice.said.isNotEmpty() && !nudged() && games.misses == misses
        return "$stop: a piece carried all the way is not taken".takeUnless { taken }
    }

    @Test
    fun aPieceCarriedAllTheWayIsTaken() = everywhere(::isNotTakenAt)

    @Test
    fun aPieceLetGoHalfwayGoesOnOrRollsBackAndIsNeverAMiss() = everywhere(::wrongAt)

    private fun everywhere(check: (Stop) -> String?) = games.withAnimations(on = false) {
        setsOut()
        val wrong = Chapter.entries.reversed().flatMap { chapter ->
            comesTo(chapter)
            chapter.stops.filter(PIECES::containsKey).mapNotNull { stop ->
                stops.open(stop)
                check(stop).also {
                    if (it != null) TestShots.take("kids-halfway-${stop.name.lowercase()}-$wide")
                    games.touch(KIDS_HOME_TAG)
                }
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun aFingerThatStopsBetweenTwoPlacesIsNoMissAndGivesNothing() = games.withAnimations(on = false) {
        val (piece, _) = isAt(Stop.FEELINGS)
        val seats = middlesOf(KIDS_SEAT_TAG).toSortedMap().values.toList()
        val pieces = middlesOf(KIDS_HELP_TAG).size
        seats.zipWithNext { one, other -> (one + other) / 2f }.forEach { between ->
            carried(piece, between)
            assertEquals("something is said between two seats", emptyList<List<Clip>>(), games.voice.said)
            assertEquals("it counts as a miss", 0, games.misses)
            assertEquals("a piece is gone", pieces, middlesOf(KIDS_HELP_TAG).size)
        }
    }

    @Test
    fun ofTwoFloorsLetGoOneRightAfterTheOtherNoneIsCalledWrong() = games.withAnimations(on = true) {
        val (_, goal) = isAt(Stop.TOWER)
        oneRightAfterTheOther(listOf("${KIDS_BLOCK_TAG}0", "${KIDS_BLOCK_TAG}1"), KIDS_BLOCK_TAG, goal)
        val stand = middlesOf(KIDS_WALL_TAG).keys.sorted()
        val inOrder = listOf("${KIDS_WALL_TAG}0", "${KIDS_WALL_TAG}1")
        assertTrue("the floors that stand: $stand", stand.isNotEmpty() && stand == inOrder.take(stand.size))
        assertFalse("it is told that it is wrong", nudged())
        assertEquals("it counts as a miss", 0, games.misses)
    }

    @Test
    fun aFloorPutOnTheCastleWhileTheOneBeforeItStillFliesRollsBackAndIsNoMiss() = games.withAnimations(on = true) {
        val (_, goal) = isAt(Stop.TOWER)
        letsGoOneByOne(listOf("${KIDS_BLOCK_TAG}0", "${KIDS_BLOCK_TAG}1"), KIDS_BLOCK_TAG, goal, last = 1f)
        assertEquals("the first floor does not fly any more", emptySet<String>(), middlesOf(KIDS_WALL_TAG).keys)
        games.pass(ms = 2 * LANDS_MS)
        assertEquals("the floors that stand", setOf("${KIDS_WALL_TAG}0"), middlesOf(KIDS_WALL_TAG).keys)
        assertFalse("it is told that it is wrong", nudged())
        assertEquals("it counts as a miss", 0, games.misses)
        carried(middlesOf(KIDS_BLOCK_TAG).getValue("${KIDS_BLOCK_TAG}1"), goal)
        val both = setOf("${KIDS_WALL_TAG}0", "${KIDS_WALL_TAG}1")
        assertEquals("it is not taken when its turn has come", both, middlesOf(KIDS_WALL_TAG).keys)
    }

    @Test
    fun anEggPutInTheBowlWhileAnotherStillFliesIsTakenToo() = games.withAnimations(on = true) {
        val (_, bowl) = isAt(Stop.BAKERY)
        letsGoOneByOne(listOf("${KIDS_EGG_TAG}0", "${KIDS_EGG_TAG}1"), KIDS_EGG_TAG, bowl, last = 1f)
        assertTrue("the first egg does not fly any more", "${KIDS_EGG_TAG}0" in middlesOf(KIDS_EGG_TAG))
        games.pass(ms = 2 * LANDS_MS)
        assertEquals("the eggs that are left", setOf("${KIDS_EGG_TAG}2"), middlesOf(KIDS_EGG_TAG).keys)
        assertFalse("one of them is told that it is wrong", nudged())
        assertEquals("it counts as a miss", 0, games.misses)
    }

    @Test
    fun twoPotsLetGoOneRightAfterTheOtherAreBothPoured() = games.withAnimations(on = true) {
        val (_, bowl) = isAt(Stop.PAINTS)
        val wanted = stops.market.wanted()
        oneRightAfterTheOther(wanted.from.map { "$KIDS_POT_TAG${it.ordinal}" }, KIDS_POT_TAG, bowl)
        assertTrue("$wanted cannot be stirred yet", games.stillThere(KIDS_BOWL_TAG))
        assertFalse("one of them is told that it is wrong", nudged())
        assertEquals("it counts as a miss", 0, games.misses)
    }

    @Test
    fun aPieceCarriedToTheWrongPlaceIsNeverTurnedIntoTheRightOne() = games.withAnimations(on = false) {
        val (piece, right) = isAt(Stop.FEELINGS)
        val pieces = middlesOf(KIDS_HELP_TAG).size
        val wrong = middlesOf(KIDS_SEAT_TAG).values.sortedBy { (it - right).getDistance() }.drop(1)
        assertEquals(2, wrong.size)
        wrong.forEachIndexed { nth, seat ->
            val misses = games.misses
            carried(piece, seat)
            if (Stop.FEELINGS in goOn) assertEquals("a wrong seat is a miss", nth + 1, games.misses)
            assertEquals("a miss is not heard, or a sound counts as one", games.misses - misses, if (nudged()) 1 else 0)
            assertEquals("a wrong piece stays", pieces, middlesOf(KIDS_HELP_TAG).size)
        }
        wrong.forEach { seat ->
            carried(piece, piece + (seat - piece) * HALFWAY)
            assertEquals("halfway to a wrong seat fits", pieces, middlesOf(KIDS_HELP_TAG).size)
            assertFalse("a wrong seat thanks", games.voice.said.flatten().any { it.word.value == "happy" })
        }
    }

    companion object {
        private const val STEPS = 20
        private const val HALFWAY = 0.5f
        private const val LANDS_MS = 900L
        private val PIECES = mapOf(
            Stop.BAKERY to KIDS_EGG_TAG,
            Stop.BONES to KIDS_BONE_TAG,
            Stop.FEED to KIDS_FOOD_TAG,
            Stop.BRIDGE to KIDS_SHAPE_TAG,
            Stop.BOATS to KIDS_BOAT_TAG,
            Stop.TOWER to KIDS_BLOCK_TAG,
            Stop.WHALES to KIDS_FISH_TAG,
            Stop.STALL to KIDS_FRUIT_TAG,
            Stop.PAINTS to KIDS_POT_TAG,
            Stop.FEELINGS to KIDS_HELP_TAG,
        )
        private val ONE_PLACE =
            setOf(Stop.BAKERY, Stop.TOWER, Stop.WHALES, Stop.STALL, Stop.PAINTS)

        @JvmStatic
        @Parameterized.Parameters(name = "{0}x{1} {3}")
        fun screens() = listOf(
            arrayOf(1280, 800, ONE_PLACE, Step.FIRST),
            arrayOf(360, 800, PIECES.keys - Stop.BONES, Step.FIRST),
            arrayOf(800, 360, ONE_PLACE, Step.FIRST),
            arrayOf(360, 640, ONE_PLACE, Step.SIXTH),
            arrayOf(640, 360, ONE_PLACE, Step.SIXTH),
        )
    }
}
