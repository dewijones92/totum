package com.dewijones92.totum.kids

import androidx.compose.ui.test.junit4.createComposeRule
import com.dewijones92.totum.ui.kids.KIDS_HAND_TAG
import com.dewijones92.totum.ui.kids.KIDS_HOME_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class TheVoiceAndTheHandTakeTurnsTest(private val place: String) {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val stops = PlaysTheStops(compose, games)

    private fun opens() {
        val stop = Stop.entries.firstOrNull { it.name == place }
        if (stop == null) {
            compose.mainClock.autoAdvance = false
            return games.show(rounds().getValue(Game.valueOf(place)))
        }
        games.showTheVoyage(stops.at(stop))
        compose.mainClock.autoAdvance = false
        stops.open(stop)
        games.until { games.stillThere(KIDS_HOME_TAG) }
    }

    private fun rounds() = mapOf(
        Game.LISTEN to games.listening,
        Game.FIND to games.finding,
        Game.COUNT to CountRound(Language.WELSH, "🦆", Words.numbers.take(3)),
        Game.PAIRS to PairsRound(Language.WELSH, listOf("dog", "train", "dog", "train").map(games::picture)),
    )

    @Test
    fun noHandWhileAWordIsSaidAndMangoAsksAgainWithinTenSeconds() = games.withAnimations(on = false) {
        val voice = TimedKidsVoice(games.voice).also { games.timed = it }
        games.known = 0
        opens()
        var hand = false
        var hands = 0
        var silent = 0L
        var longest = 0L
        var asked = false
        val silences = mutableListOf<Long>()
        repeat(WATCHED_MS / A_LOOK_MS) {
            games.pass(A_LOOK_MS.toLong())
            val sounds = voice.sounding.value
            val now = games.stillThere(KIDS_HAND_TAG)
            val comes = now && !hand
            assertFalse("the hand comes while ${voice.saying.value?.key ?: "a sound"} is heard", comes && sounds)
            if (comes) hands++
            hand = now
            if (sounds && silent > 0) silences += silent
            asked = asked || sounds && silent >= A_PAUSE_MS
            silent = if (sounds) 0 else silent + A_LOOK_MS
            if (!asked) longest = maxOf(longest, silent)
        }
        assertTrue("no hand came at all", hands > 0)
        assertTrue("Mango did not ask again, silences $silences, then $silent", asked)
        assertTrue("nothing was said for ${longest}ms, silences $silences, then $silent", longest <= WITHIN_MS)
        assertEquals("a word was cut off", emptyList<String>(), voice.cut)
    }

    companion object {
        private const val WATCHED_MS = 17_000
        private const val A_LOOK_MS = 100
        private const val WITHIN_MS = 10_000L
        private const val A_PAUSE_MS = 3_000L

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun places() = Stop.entries.map { it.name } + Game.entries.map { it.name }
    }
}
