package com.dewijones92.totum.kids

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.ui.kids.KIDS_BOWL_TAG
import com.dewijones92.totum.ui.kids.KIDS_FISH_TAG
import com.dewijones92.totum.ui.kids.KIDS_FRUIT_TAG
import com.dewijones92.totum.ui.kids.KIDS_LANTERN_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAINT_BOWL_TAG
import com.dewijones92.totum.ui.kids.KIDS_POT_TAG
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

internal class PlaysTheMarket(private val compose: ComposeContentTestRule, private val games: KidsGamesShown) {

    fun theStall() {
        repeat(CUSTOMERS) { serve(many()) }
        games.untilItEnds()
    }

    fun theWhales() {
        repeat(CUSTOMERS) { repeat(many()) { games.touch("${KIDS_FISH_TAG}0") } }
        games.untilItEnds()
    }

    private fun many(): Int {
        val number = games.voice.said.flatten().dropLast(1).last().word
        return Words.numbers.indexOfFirst { it.id == number } + 1
    }

    fun serve(count: Int) {
        val fruit = NightMarket.FRUIT.indexOfFirst { it.word == asked() }
        repeat(count) { games.touch("$KIDS_FRUIT_TAG$fruit") }
    }

    fun theLanterns() {
        val row = games.voice.said.last().map { it.word }
        val colours = Mixed.entries.map { it.word }.filter { it in row }
        val like = NightMarket.lanterns(games.sizeOf(Stop.LANTERNS), Random)
        val named = like.row.zip(row).toMap()
        like.row.drop(like.hung).map(named::getValue).forEach {
            games.touch("$KIDS_LANTERN_TAG${colours.indexOf(it)}")
        }
        games.untilItEnds()
    }

    fun thePaints() {
        repeat(Mixed.entries.size) { mix() }
        games.untilItEnds()
    }

    fun mix() {
        wanted().from.forEach { games.touch("$KIDS_POT_TAG${it.ordinal}") }
        games.pressedInstead?.invoke(KIDS_BOWL_TAG) ?: stirs(turns = MORE_THAN_ENOUGH)
        games.until { !games.stillThere(KIDS_BOWL_TAG) }
    }

    fun stirs(turns: Float) {
        if (!games.hurried) games.untilItIsQuiet()
        val bowl = games.shown(KIDS_PAINT_BOWL_TAG, inside = true).single().boundsInRoot
        val board = compose.onNodeWithTag(KIDS_BOWL_TAG)
        val middle = Offset(bowl.center.x, bowl.top + bowl.height * RIM) - board.fetchSemanticsNode().positionInRoot
        val reach = bowl.width * 0.3f
        board.performTouchInput {
            fun at(turn: Float) = (turn * 2 * PI.toFloat()).let { middle + Offset(cos(it), sin(it)) * reach }
            down(at(0f))
            (1..STEPS).forEach { moveTo(at(turns * it / STEPS)) }
            up()
        }
        compose.waitForIdle()
    }

    fun wanted(): Mixed = Mixed.entries.first { it.word == asked() }

    private fun asked(): WordId = games.voice.said.flatten().last().word

    private companion object {
        const val CUSTOMERS = 3
        const val MORE_THAN_ENOUGH = 3.2f
        const val RIM = 0.42f
        const val STEPS = 60
    }
}
