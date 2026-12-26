package com.dewijones92.totum.ui

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.treat.TreatChoice
import com.dewijones92.totum.treat.TreatStatus
import com.dewijones92.totum.ui.treat.treatStatusText
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TreatWordsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val choice = TreatChoice(pinKey = "k", targetId = "tv", targetLabel = "Living room", minutes = 30)

    private fun ready(pinTitle: String?, expected: String) {
        composeTestRule.setContent {
            TotumTheme { Text(treatStatusText(TreatStatus.Ready, choice, pinTitle, nowMs = 0)) }
        }
        composeTestRule.onNodeWithText(expected).assertIsDisplayed()
    }

    @Test
    fun readyNamesWhatPlaysWhereAndForHowLong() =
        ready("Cartoons", "▶️ Cartoons on Living room · 30 min, then it switches off")

    @Test
    fun readyWithItsPinGoneSaysSoBeforeATap() = ready(null, "❌ The chosen treat is no longer pinned")
}
