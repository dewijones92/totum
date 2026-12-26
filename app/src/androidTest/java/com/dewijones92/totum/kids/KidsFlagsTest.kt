package com.dewijones92.totum.kids

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_LANGUAGE_TAG
import com.dewijones92.totum.ui.kids.Weather
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class KidsFlagsTest {

    @get:Rule
    val compose = createComposeRule()

    private val games = KidsGamesShown(compose)

    private fun everyLanguage(dark: Boolean) = games.showFour(
        dark,
        Language.entries.map { ListenRound(it, games.listening.pictures) }.zip(
            listOf(Weather.SNOW, Weather.EVENING, Weather.RAIN),
        ),
    )

    @Test
    fun theSignOfARoundIsReadAsTheNameOfItsLanguageAndNotAsAFlag() {
        everyLanguage(dark = false)
        val signs = compose.onAllNodesWithTag(KIDS_LANGUAGE_TAG).fetchSemanticsNodes().map { it.config }
        assertEquals(
            listOf(listOf("中文", "Mandarin"), listOf("Cymraeg", "Welsh"), listOf("English")),
            signs.map { sign -> sign[SemanticsProperties.Text].map { it.text } },
        )
        signs.forEach { assertNull("a flag is read out", it.getOrNull(SemanticsProperties.ContentDescription)) }
        TestShots.take("kids-flags")
    }

    @Test
    fun atNightTheFlagsAreAsClear() {
        everyLanguage(dark = true)
        TestShots.take("kids-flags-night")
    }
}
