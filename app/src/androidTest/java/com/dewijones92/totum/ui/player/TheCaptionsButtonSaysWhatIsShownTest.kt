package com.dewijones92.totum.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.playback.SubtitleChoice
import com.dewijones92.totum.theme.TotumTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The wish for captions goes along to every item. Tile, icon and menu say what this one shows for it. */
@RunWith(AndroidJUnit4::class)
class TheCaptionsButtonSaysWhatIsShownTest {

    @get:Rule
    val compose = createComposeRule()

    private val off = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.subtitles_off)
    private val captions =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.subtitles)
    private var settings by mutableStateOf(asking("en", SubtitleChoice("cy", "Cymraeg")))

    @Test
    fun aLanguageThatItDoesNotHaveIsOff() {
        compose.setContent { TotumTheme { SubtitleMenu(settings, there = null) } }

        icon().assert(hasStateDescription(off))
        settings = asking("cy", SubtitleChoice("cy", "Cymraeg"))
        icon().assert(hasStateDescription("Cymraeg"))
    }

    @Test
    fun aCousinOfTheLanguageIsNamed() {
        settings = asking("en", SubtitleChoice("cy", "Cymraeg"), SubtitleChoice("en-GB", "English (UK)"))
        compose.setContent { TotumTheme { Column { SubtitleTile(settings, there = null) } } }

        compose.onNodeWithText("English (UK)").assertIsDisplayed()
        compose.onAllNodesWithText(off).assertCountEquals(0)
    }

    @Test
    fun theMenuMarksWhatIsShown() {
        settings = asking("en", SubtitleChoice("cy", "Cymraeg"), SubtitleChoice("en-GB", "English (UK)"))
        compose.setContent { TotumTheme { SubtitleMenu(settings, there = null) } }

        icon().assert(hasStateDescription("English (UK)")).performClick()
        compose.onAllNodesWithText("●").assertCountEquals(1)
    }

    private fun icon() = compose.onNodeWithContentDescription(captions)

    private fun asking(language: String, vararg offered: SubtitleChoice) =
        VideoSettings(QualityControl.None, 1f, {}, offered.toList(), language)
}
