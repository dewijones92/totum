package com.dewijones92.totum.kids

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_LANGUAGE_TAG
import com.dewijones92.totum.ui.kids.Weather
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class KidsWeatherTest(private val weather: String, private val dark: Boolean) {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)
    private val night = if (dark) "-night" else ""

    @Test
    fun everyGameInThisWeather() {
        val rounds = listOf(
            games.listening.copy(heard = listOf(0, 2)),
            games.finding,
            CountRound(Language.WELSH, "🦕", Words.numbers.take(5), counted = listOf(0, 1)),
            PairsRound(Language.WELSH, listOf("dog", "bear", "dog", "bear").map(games::picture)).tap(0).round,
        )
        games.showFour(dark, rounds.map { it to Weather.valueOf(weather) })
        compose.onAllNodesWithTag(KIDS_LANGUAGE_TAG).assertCountEquals(rounds.size)
        TestShots.take("kids-weather-${weather.lowercase()}$night")
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0} dark={1}")
        fun every() = Weather.entries.flatMap { listOf(arrayOf<Any>(it.name, false), arrayOf<Any>(it.name, true)) }
    }
}
