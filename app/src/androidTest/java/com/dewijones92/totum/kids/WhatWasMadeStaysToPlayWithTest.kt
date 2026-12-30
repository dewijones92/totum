package com.dewijones92.totum.kids

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.FIRST_POINTS_MS
import com.dewijones92.totum.ui.kids.KIDS_CAKE_TAG
import com.dewijones92.totum.ui.kids.KIDS_DRUM_TAG
import com.dewijones92.totum.ui.kids.KIDS_GO_ON_TAG
import com.dewijones92.totum.ui.kids.KIDS_HAND_TAG
import com.dewijones92.totum.ui.kids.KIDS_HEIGHT_TAG
import com.dewijones92.totum.ui.kids.KIDS_HERO_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import com.dewijones92.totum.ui.kids.KIDS_KEY_TAG
import com.dewijones92.totum.ui.kids.KIDS_MAP_TAG
import com.dewijones92.totum.ui.kids.KIDS_NIGHT_SKY_TAG
import com.dewijones92.totum.ui.kids.KIDS_RIDE_TAG
import com.dewijones92.totum.ui.kids.KIDS_SCENE_TAG
import com.dewijones92.totum.ui.kids.KIDS_STRINGS_TAG
import com.dewijones92.totum.ui.kids.KIDS_TOY_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WhatWasMadeStaysToPlayWithTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun toys() = compose.onAllNodesWithTag(KIDS_TOY_TAG, useUnmergedTree = true)

    private val playsItself = mapOf(
        Stop.BAKERY to KIDS_CAKE_TAG,
        Stop.TRACE to KIDS_HERO_TAG,
        Stop.PIANO to "${KIDS_KEY_TAG}2",
        Stop.ECHO to "${KIDS_DRUM_TAG}0",
        Stop.GUITAR to KIDS_STRINGS_TAG,
        Stop.FIREWORKS to KIDS_NIGHT_SKY_TAG,
    )

    @Test
    fun everyPlaceAnswersATouchWhenItIsDone() = games.withAnimations(on = false) {
        games.showTheVoyage(stops.at(Stop.PATCH), widthDp = 1280, heightDp = 800)
        val played = mutableSetOf<Stop>()
        var now = Stop.PATCH
        games.whileItStays = {
            val heard = games.heard
            val own = playsItself[now]
            if (now == Stop.RINGS) {
                assertTrue("the plane does not fly on", games.stillThere(KIDS_HEIGHT_TAG))
            } else {
                if (own != null) games.touch(own) else toys()[0].performClick()
                compose.waitForIdle()
                assertTrue("$now does not answer", games.heard > heard)
            }
            games.pass(ms = 1_000)
            assertTrue("$now ends under the hand", games.stillThere(KIDS_GO_ON_TAG))
            TestShots.take("kids-stays-${now.name.lowercase()}-tablet")
            played += now
        }
        Stop.entries.forEach { stop ->
            now = stop
            stops.open(stop)
            stops.play(stop)
            if (stop.endsItsChapter) games.touch(KIDS_SCENE_TAG)
            assertTrue("$stop is not done", stop in games.voyage.stickers)
        }
        assertEquals(Stop.entries.toSet() - Stop.FLIGHT - Stop.PARTY, played)
    }

    private fun done(rides: Boolean = false) {
        games.showTheVoyage(stops.at(Stop.WASH), widthDp = 1280, heightDp = 800, rides = false)
        stops.open(Stop.WASH)
        if (rides) games.rides()
        games.whileItStays = { throw Stays() }
        runCatching { stops.play(Stop.WASH) }.onFailure { if (it !is Stays) throw it }
        assertTrue("the train is not there", games.stillThere(KIDS_GO_ON_TAG))
    }

    private class Stays : RuntimeException()

    @Test
    fun theHandPointsAtTheTrainAndLaterItLeavesByItself() = games.withAnimations(on = false) {
        done()
        games.pass(FIRST_POINTS_MS - 2_000)
        assertFalse("the hand is in a hurry", games.stillThere(KIDS_HAND_TAG))
        games.until(atMostMs = 5_000) { games.stillThere(KIDS_HAND_TAG) }
        assertTrue("the hand does not show the way on", games.stillThere(KIDS_HAND_TAG))
        TestShots.take("kids-hand-at-the-train-tablet")
        toys()[0].performClick()
        compose.waitForIdle()
        assertFalse("the hand stays in front of a child who plays", games.stillThere(KIDS_HAND_TAG))
        repeat(4) {
            games.pass(ms = 15_000)
            assertTrue("it is taken away from a child who plays", games.stillThere(KIDS_GO_ON_TAG))
            toys()[0].performClick()
            compose.waitForIdle()
        }
        games.pass(ms = 25_000)
        assertTrue("it is gone after 25 quiet seconds", games.stillThere(KIDS_GO_ON_TAG))
        games.pass(ms = 15_000)
        assertTrue("the train never leaves", games.stillThere(KIDS_MAP_TAG))
        assertEquals(Stop.TOWER, games.voyage.train)
    }

    @Test
    fun aTouchOnTheTrainIsTheBeginningOfTheNextRide() = games.withAnimations(on = false) {
        done(rides = true)
        games.touch(KIDS_GO_ON_TAG)
        assertTrue("the next ride does not begin", games.stillThere(KIDS_RIDE_TAG))
        assertEquals(Stop.TOWER, games.voyage.train)
    }

    @Test
    fun homeCountsWhatWasMadeAsDone() = games.withAnimations(on = false) {
        done()
        assertTrue("it is kept only when the train leaves", Stop.WASH in games.voyage.stickers)
        games.touch(KIDS_HOME_TAG)
        assertTrue(games.stillThere(KIDS_MAP_TAG))
        assertEquals(Stop.TOWER, games.voyage.train)
    }

    @Test
    fun whenTheVisitIsOverNothingKeepsTheChild() = games.withAnimations(on = false) {
        games.showTheVoyage(stops.at(Stop.WASH), widthDp = 1280, heightDp = 800)
        stops.open(Stop.WASH)
        games.endsInMs = 0
        games.whileItStays = { throw Stays() }
        stops.play(Stop.WASH)
        assertFalse(games.stillThere(KIDS_HOME_TAG))
        assertEquals(Stop.TOWER, games.voyage.train)
    }
}
