package com.dewijones92.totum.kids

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.dewijones92.totum.ui.kids.KIDS_CARD_TAG
import com.dewijones92.totum.ui.kids.KIDS_HAND_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ATabletLeftAloneGoesQuietTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun saidWithin(ms: Long): Int {
        val before = games.voice.said.size
        repeat((ms / A_WHILE_MS).toInt()) { games.pass(A_WHILE_MS) }
        return games.voice.said.size - before
    }

    @Test
    fun mangoAsksAFewTimesAndThenWaitsForATouch() = games.withAnimations(on = false) {
        games.show(games.finding, widthDp = 1280, heightDp = 800)
        assertEquals(3, saidWithin(FOUR_MINUTES_MS))
        assertEquals("Mango talks to an empty room", 0, saidWithin(FOUR_MINUTES_MS))
        games.touch("${KIDS_CARD_TAG}1")
        assertEquals("nobody asks a child that came back", 3, saidWithin(FOUR_MINUTES_MS))
    }

    @Test
    fun aPlaceThatIsPlayedByNobodyFallsSilentToo() = games.withAnimations(on = false) {
        games.known = 0
        games.showTheVoyage(stops.at(Stop.PIANO), widthDp = 1280, heightDp = 800)
        stops.open(Stop.PIANO)
        assertTrue("nothing is said at all", saidWithin(FOUR_MINUTES_MS) > 0)
        assertEquals("it talks to an empty room", 0, saidWithin(FOUR_MINUTES_MS))
    }

    @Test
    fun offTheScreenNothingIsAskedAndBackOnItMangoAsksAgain() = games.withAnimations(on = false) {
        val screen = Screen()
        compose.runOnUiThread { screen.lifecycle.currentState = Lifecycle.State.RESUMED }
        games.owner = screen
        games.show(games.finding, widthDp = 1280, heightDp = 800)
        compose.runOnUiThread { screen.lifecycle.currentState = Lifecycle.State.CREATED }
        assertEquals("the games ask where nobody sees them", 0, saidWithin(A_MINUTE_MS))
        compose.runOnUiThread { screen.lifecycle.currentState = Lifecycle.State.RESUMED }
        assertTrue("nobody asks after the return", saidWithin(TEN_SECONDS_MS) > 0)
    }

    @Test
    fun whenTheVisitIsOverMangoAsksNoMore() = games.withAnimations(on = false) {
        games.endsInMs = 0
        games.show(games.finding, widthDp = 1280, heightDp = 800)
        assertEquals("the child is asked to go on after its time", 0, saidWithin(A_MINUTE_MS))
    }

    @Test
    fun theHandComesThoughTheVoiceHangs() = games.withAnimations(on = false) {
        games.known = 0
        games.voice.sounding.value = true
        games.show(games.finding)
        games.until { games.stillThere(KIDS_HAND_TAG) }
        assertTrue("the hand waits for a voice that never ends", games.stillThere(KIDS_HAND_TAG))
    }

    @Test
    fun theHandComesThoughNothingIsHeard() = games.withAnimations(on = false) {
        games.known = 0
        games.show(games.finding)
        games.until(atMostMs = 3_000) { games.stillThere(KIDS_HAND_TAG) }
        assertTrue("the hand waits for a voice that is off", games.stillThere(KIDS_HAND_TAG))
    }

    private class Screen : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    private companion object {
        const val A_WHILE_MS = 500L
        const val TEN_SECONDS_MS = 10_000L
        const val A_MINUTE_MS = 60_000L
        const val FOUR_MINUTES_MS = 240_000L
    }
}
