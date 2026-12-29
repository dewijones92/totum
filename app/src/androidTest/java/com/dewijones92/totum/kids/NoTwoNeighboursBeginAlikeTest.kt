package com.dewijones92.totum.kids

import androidx.compose.ui.test.junit4.createComposeRule
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_WORLD_TAG
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class NoTwoNeighboursBeginAlikeTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun begins(stop: Stop): Movement? {
        games.guided.clear()
        stops.open(stop)
        fun first() = games.guided.firstOrNull { it != Act.MAP }
        games.until { first() != null }
        games.touch(KIDS_HOME_TAG)
        return first()?.movement
    }

    @Test
    fun onlyThePairsNamedHereBeginWithTheSameMovement() = games.withAnimations(on = false) {
        games.known = 0
        games.showTheVoyage(Voyage(train = Stop.FIREWORKS, stickers = Stop.entries.toSet(), candles = 1))
        val alike = Chapter.entries.reversed().flatMap { chapter ->
            if (chapter != Chapter.FESTIVAL) games.touch("$KIDS_WORLD_TAG${chapter.name.lowercase()}")
            val begun = chapter.stops.map { it to begins(it) }
            val silent = begun.filter { it.second == null }.map { it.first }
            assertEquals("a place asks for nothing", emptyList<Stop>(), silent)
            begun.zipWithNext().filter { (one, other) -> one.second == other.second }.map { it.first.first }
        }
        assertEquals(ALIKE, alike.toSet())
    }

    private companion object {
        val ALIKE = setOf(Stop.PATCH, Stop.BONES, Stop.BRIDGE, Stop.ECHO, Stop.PAINTS)
    }
}
