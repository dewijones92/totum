package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_BLOCK_TAG
import com.dewijones92.totum.ui.kids.KIDS_BOAT_TAG
import com.dewijones92.totum.ui.kids.KIDS_BONE_TAG
import com.dewijones92.totum.ui.kids.KIDS_BOWL_TAG
import com.dewijones92.totum.ui.kids.KIDS_BOW_TAG
import com.dewijones92.totum.ui.kids.KIDS_CANDLES_TAG
import com.dewijones92.totum.ui.kids.KIDS_CANDLE_TAG
import com.dewijones92.totum.ui.kids.KIDS_EGG_TAG
import com.dewijones92.totum.ui.kids.KIDS_FIELD_TAG
import com.dewijones92.totum.ui.kids.KIDS_FOOD_TAG
import com.dewijones92.totum.ui.kids.KIDS_GO_ON_TAG
import com.dewijones92.totum.ui.kids.KIDS_HEIGHT_TAG
import com.dewijones92.totum.ui.kids.KIDS_HELP_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_MUD_TAG
import com.dewijones92.totum.ui.kids.KIDS_NEST_TAG
import com.dewijones92.totum.ui.kids.KIDS_NIGHT_SKY_TAG
import com.dewijones92.totum.ui.kids.KIDS_PUMPKIN_TAG
import com.dewijones92.totum.ui.kids.KIDS_SAND_TAG
import com.dewijones92.totum.ui.kids.KIDS_SHAPE_TAG
import com.dewijones92.totum.ui.kids.KIDS_STAR_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import com.dewijones92.totum.ui.kids.KIDS_STRINGS_TAG
import com.dewijones92.totum.ui.kids.KIDS_TRAY_TAG
import com.dewijones92.totum.ui.kids.KIDS_WATER_TAG
import org.junit.Assert.assertEquals
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

internal class PlaysTheStops(private val compose: ComposeContentTestRule, private val games: KidsGamesShown) {

    val music = PlaysTheMusic(games)
    val market = PlaysTheMarket(compose, games)

    fun at(stop: Stop) =
        Voyage(train = stop, stickers = Stop.entries.filter { it < stop }.toSet(), patches = 1, candles = 1)

    fun open(stop: Stop) = games.touch("$KIDS_STOP_TAG${stop.name.lowercase()}")

    fun bothWaysUp(stop: Stop, half: () -> Unit) {
        val name = stop.name.lowercase()
        games.showTheVoyage(at(stop), widthDp = 1280, heightDp = 800)
        open(stop)
        TestShots.take("kids-$name-tablet")
        half()
        TestShots.take("kids-$name-tablet-half")
        games.touch(KIDS_HOME_TAG)
        games.turn(widthDp = 360, heightDp = 800)
        compose.waitForIdle()
        open(stop)
        half()
        TestShots.take("kids-$name")
        games.touch(KIDS_HOME_TAG)
        games.turn(widthDp = 800, heightDp = 360)
        compose.waitForIdle()
        open(stop)
        half()
        TestShots.take("kids-$name-sideways")
        assertEquals("a stop that was left counts as done", stop, games.voyage.train)
    }

    @Suppress("CyclomaticComplexMethod")
    fun play(stop: Stop) = when (stop) {
        Stop.PATCH -> thePatch()
        Stop.BAKERY -> theBakery()
        Stop.FLIGHT -> theFlight()
        Stop.PARTY -> theParty()
        Stop.DIG -> rubbed(KIDS_SAND_TAG, Valley.digging(games.sizeOf(stop)))
        Stop.BONES -> put(KIDS_BONE_TAG, Valley.bones(games.sizeOf(stop), Random))
        Stop.FEED -> put(KIDS_FOOD_TAG, Valley.meal(games.sizeOf(stop), Random))
        Stop.EGG -> rubbed(KIDS_NEST_TAG)
        Stop.BRIDGE -> put(KIDS_SHAPE_TAG, Harbour.bridge(games.sizeOf(stop), Random))
        Stop.BOATS -> put(KIDS_BOAT_TAG, Harbour.boats(games.sizeOf(stop), Random))
        Stop.WASH -> rubbed(KIDS_MUD_TAG, Harbour.mud(games.sizeOf(stop)))
        Stop.TOWER -> put(KIDS_BLOCK_TAG, Harbour.tower(games.sizeOf(stop), Random))
        Stop.PIANO -> music.thePiano()
        Stop.GUITAR -> rubbed(KIDS_STRINGS_TAG, MusicMeadow.strums(games.sizeOf(stop)).strums)
        Stop.ECHO -> music.theEcho()
        Stop.SOUNDS -> music.theSounds()
        Stop.WHALES -> market.theWhales()
        Stop.TRACE -> rubbed(KIDS_WATER_TAG, times = 4 * SeaAndSky.ways(games.sizeOf(stop), ride = 0).size)
        Stop.RINGS -> rubbed(KIDS_HEIGHT_TAG, SeaAndSky.rings(games.sizeOf(stop), Random).heights.size)
        Stop.STARS -> put(KIDS_STAR_TAG, SeaAndSky.stars(games.sizeOf(stop), ride = 0).stars.size)
        Stop.STALL -> market.theStall()
        Stop.LANTERNS -> market.theLanterns()
        Stop.PAINTS -> market.thePaints()
        Stop.FEELINGS -> put(KIDS_HELP_TAG, NightMarket.feelings(games.sizeOf(stop), Random))
        Stop.RAINBOW -> rubbed(KIDS_BOW_TAG, times = 7)
        Stop.FIREWORKS -> rubbed(KIDS_NIGHT_SKY_TAG, times = 6)
    }

    fun most(tag: String) {
        repeat(EASIEST - 1) { games.touch("$tag$it") }
    }

    fun rubOne(tag: String) {
        games.untilItIsQuiet()
        games.pressedInstead?.let { return it(tag) }
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun put(tag: String, sorting: Sorting) = put(tag, sorting.pieces.count { it.goesTo != null })

    private fun put(tag: String, things: Int) {
        repeat(things) { games.touch("$tag$it") }
        games.untilItEnds()
    }

    private fun rubbed(tag: String, times: Int = EASIEST) {
        repeat(times) { rubOne(tag) }
        games.untilItEnds()
    }

    private fun thePatch() {
        PumpkinField.of(games.voyage.patchesPlayed).finds.forEach { find ->
            games.untilItIsQuiet()
            games.pressedInstead?.invoke(KIDS_FIELD_TAG) ?: drivesTo(find)
            games.pass(ms = 3_000)
        }
        PumpkinSize.entries.forEach { games.touch("$KIDS_PUMPKIN_TAG${it.name}") }
        games.untilItEnds()
    }

    private fun drivesTo(find: Find) {
        compose.onNodeWithTag(KIDS_FIELD_TAG).performTouchInput {
            click(Offset(width * find.at.x, height * find.at.y))
        }
    }

    private fun theBakery() {
        repeat(Baking.MOST_EGGS) { games.touch("$KIDS_EGG_TAG$it") }
        games.pressedInstead?.invoke(KIDS_BOWL_TAG) ?: stirs()
        games.pass(ms = 6_000)
        games.touch(KIDS_TRAY_TAG)
        games.pass(ms = 3_000)
        repeat(2) { games.touch(KIDS_GO_ON_TAG) }
        repeat(games.voyage.candles) { games.touch("$KIDS_CANDLE_TAG$it") }
        games.untilItEnds()
    }

    private fun theFlight() {
        games.until { games.stillThere(KIDS_GO_ON_TAG) }
        games.touch(KIDS_GO_ON_TAG)
    }

    private fun stirs() {
        compose.onNodeWithTag(KIDS_BOWL_TAG).performTouchInput {
            val middle = Offset(center.x, center.y * 0.9f)
            fun at(turn: Float) = (turn * 2 * PI.toFloat()).let { middle + Offset(cos(it), sin(it)) * (width * 0.3f) }
            down(at(0f))
            (1..60).forEach { moveTo(at(it / 15f)) }
            up()
        }
    }

    private fun theParty() {
        repeat(games.voyage.luggage.cake.candles) {
            games.touch(KIDS_CANDLES_TAG)
        }
        games.pass(ms = 2_000)
        games.touch(KIDS_GO_ON_TAG)
    }

    private companion object {
        const val EASIEST = 3
    }
}

internal const val ENDS_MS = 9_000L
