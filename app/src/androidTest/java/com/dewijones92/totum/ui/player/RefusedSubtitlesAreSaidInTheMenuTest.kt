package com.dewijones92.totum.ui.player

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.playback.SubtitleChoice
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class RefusedSubtitlesAreSaidInTheMenuTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var askedAgain = 0

    private fun open(refused: Boolean, byNight: Boolean = false) {
        compose.setContent {
            TotumTheme(darkTheme = byNight) {
                VideoSettingsControls(
                    VideoSettings(
                        quality = QualityControl.None.copy(onAskForSubtitlesAgain = { askedAgain++ }),
                        speed = 1f,
                        onSetSpeed = {},
                        subtitles = listOf(SubtitleChoice("en", "English"), SubtitleChoice("cy", "Welsh")),
                        subtitleLanguage = "en",
                        subtitlesRefused = refused,
                    ),
                )
            }
        }
        compose.onNodeWithContentDescription(context.getString(R.string.subtitles)).performClick()
    }

    @Test
    fun theMenuSaysTheSubtitlesWereRefusedAndAsksAgain() {
        open(refused = true)

        compose.onNodeWithText(context.getString(R.string.subtitles_refused)).assertIsDisplayed().assertIsNotEnabled()
        TestShots.take("subtitles-refused")
        compose.onNodeWithText(context.getString(R.string.subtitles_ask_again)).performClick()

        assertEquals(1, askedAgain)
    }

    @Test
    fun theRefusalIsReadableByNightToo() {
        open(refused = true, byNight = true)

        compose.onNodeWithText(context.getString(R.string.subtitles_refused)).assertIsDisplayed().assertIsNotEnabled()
        TestShots.take("subtitles-refused-by-night")
    }

    @Test
    fun subtitlesThatCameSayNothing() {
        open(refused = false)

        compose.onNodeWithText("English").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.subtitles_refused)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.subtitles_ask_again)).assertDoesNotExist()
    }
}
