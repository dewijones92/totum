package com.dewijones92.totum.kids

import com.dewijones92.totum.ui.kids.KIDS_FRUIT_TAG
import com.dewijones92.totum.ui.kids.KIDS_LANTERN_TAG
import com.dewijones92.totum.ui.kids.KIDS_PAINT_TAG

internal class PlaysTheMarket(private val games: KidsGamesShown) {

    fun theStall() {
        (1..CUSTOMERS).forEach(::serve)
        games.pass(ENDS_MS)
    }

    fun serve(count: Int) {
        val fruit = NightMarket.FRUIT.indexOfFirst { it.word == asked() }
        repeat(count) { games.touch("$KIDS_FRUIT_TAG$fruit") }
    }

    fun theLanterns() {
        val row = games.voice.said.last().map { it.word }
        val colours = Mixed.entries.map { it.word }.filter { it in row }
        row.distinct().forEach { games.touch("$KIDS_LANTERN_TAG${colours.indexOf(it)}") }
        games.pass(ENDS_MS)
    }

    fun thePaints() {
        repeat(Mixed.entries.size) { mix() }
        games.pass(ENDS_MS)
    }

    fun mix() = wanted().from.forEach { games.touch("$KIDS_PAINT_TAG${it.ordinal}") }

    fun wanted(): Mixed = Mixed.entries.first { it.word == asked() }

    private fun asked(): WordId = games.voice.said.flatten().last().word

    private companion object {
        const val CUSTOMERS = 3
    }
}
