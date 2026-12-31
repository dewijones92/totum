package com.dewijones92.totum.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.data.labels.pages.NightTally
import com.dewijones92.totum.labels.LabelsProgress
import com.dewijones92.totum.labels.Power
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.assertWordsShowWhole
import com.dewijones92.totum.ui.common.LocalNow
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant

class TheLabelsRowSaysWhyItWaitsTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = Instant.parse("2030-01-11T12:00:00Z")
    private val lastNight = now.minus(Duration.ofHours(5)).toEpochMilli()
    private var on by mutableStateOf(true)
    private var progress by mutableStateOf(LabelsProgress(read = 640, of = 1_830))
    private var power by mutableStateOf(Power(plugged = false, low = false))

    private fun words(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun says(id: Int) {
        compose.waitForIdle()
        compose.onNodeWithText(words(id), substring = true).assertIsDisplayed()
    }

    private fun show(letters: Float) = compose.setContent {
        val pxPerDp = LocalWindowInfo.current.containerSize.width / WIDTH_DP
        CompositionLocalProvider(LocalNow provides now, LocalDensity provides Density(pxPerDp, letters)) {
            TotumTheme(darkTheme = false) {
                Surface(Modifier.size(WIDTH_DP.dp, HEIGHT_DP.dp)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        LabelsWhileChargingRow(on, progress, power, onChange = { on = it })
                    }
                }
            }
        }
    }

    @Test
    fun itSaysHowFarItIsWhyItWaitsAndWhatTheLastNightBrought() {
        show(letters = 1f)
        compose.onNodeWithText("640 of 1830", substring = true).assertIsDisplayed()
        says(R.string.settings_labels_waits_charger)
        TestShots.take("labels-wait-for-the-charger")

        power = Power(plugged = true, low = false)
        says(R.string.settings_labels_waits_you)

        progress = progress.copy(
            read = 822,
            enough = true,
            lastNight = NightTally(at = lastNight, asks = 200, descriptions = 182, transcripts = 96, labelled = 41),
        )
        says(R.string.settings_labels_waits_tomorrow)
        compose.onNodeWithText(LAST_NIGHT, substring = true).assertIsDisplayed()
        TestShots.take("labels-after-a-night")

        progress = progress.copy(refused = true)
        says(R.string.settings_labels_waits_youtube)
        TestShots.take("labels-youtube-said-slow-down")

        on = false
        compose.waitForIdle()
        compose.onNodeWithText(words(R.string.settings_labels_waits_youtube), substring = true).assertDoesNotExist()
        compose.onNodeWithText(LAST_NIGHT, substring = true).assertIsDisplayed()
    }

    @Test
    fun onASmallScreenWithTheLargestLettersAllOfItCanBeRead() {
        progress = progress.copy(
            lastNight = NightTally(at = lastNight, asks = 200, descriptions = 182, transcripts = 96, labelled = 41),
        )
        show(letters = 2f)
        compose.assertWordsShowWhole("the labels row", hasText(LAST_NIGHT, substring = true))
        TestShots.take("labels-while-charging-largest-letters")
    }

    private companion object {
        const val WIDTH_DP = 360f
        const val HEIGHT_DP = 640f
        const val LAST_NIGHT = "5 hours ago: descriptions read 182, transcripts read 96, new labels 41."
    }
}
