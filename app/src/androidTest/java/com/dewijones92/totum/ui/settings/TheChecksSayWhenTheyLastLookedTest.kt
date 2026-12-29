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
import com.dewijones92.totum.jobs.BackgroundCheck
import com.dewijones92.totum.jobs.InMemoryLastRunStore
import com.dewijones92.totum.jobs.LastRuns
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.assertWordsShowWhole
import com.dewijones92.totum.ui.common.LocalNow
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant

class TheChecksSayWhenTheyLastLookedTest {
    @get:Rule
    val compose = createComposeRule()

    private val now = Instant.parse("2030-01-11T12:00:00Z")
    private var at = now
    private val runs = LastRuns(InMemoryLastRunStore()) { at.toEpochMilli() }
    private var metered by mutableStateOf(false)

    private fun show(letters: Float) = compose.setContent {
        val pxPerDp = LocalWindowInfo.current.containerSize.width / WIDTH_DP
        CompositionLocalProvider(LocalNow provides now, LocalDensity provides Density(pxPerDp, letters)) {
            TotumTheme(darkTheme = false) {
                Surface(Modifier.size(WIDTH_DP.dp, HEIGHT_DP.dp)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { BackgroundChecksRow(runs, metered) }
                }
            }
        }
    }

    private fun looked(check: BackgroundCheck, ago: Duration, found: String) {
        at = now.minus(ago)
        runs.succeeded(check.job, found)
    }

    private fun threeLooks() {
        looked(BackgroundCheck.NEW_UPLOADS, Duration.ofHours(2), "3 new")
        looked(BackgroundCheck.GROUP_NEWS, Duration.ofMinutes(20), "nothing new, could not be read: 1")
        at = now.minus(Duration.ofHours(6))
        runs.failed(BackgroundCheck.NEW_CONTENT.job, "no network")
    }

    private fun says(line: String) {
        compose.waitForIdle()
        compose.onNodeWithText(line).assertIsDisplayed()
    }

    @Test
    fun eachCheckSaysWhenItLastLookedWhatItFoundAndWhyItWaits() {
        show(letters = 1f)
        says("$UPLOADS: not looked yet.")

        compose.runOnIdle { threeLooks() }
        says("$UPLOADS: last looked 2 hours ago: 3 new.")
        says("👥 News in your groups: last looked 20 minutes ago: nothing new, could not be read: 1.")
        says("🔔 New episodes and videos: ❌ failed 6 hours ago: no network.")
        says("$PICTURES: not looked yet.")
        TestShots.take("checks-last-looked")

        metered = true
        says("$UPLOADS: last looked 2 hours ago: 3 new. 📶 It waits for Wi-Fi.")
        says("$PICTURES: not looked yet. 📶 It waits for Wi-Fi.")
        says("🔔 New episodes and videos: ❌ failed 6 hours ago: no network.")
        TestShots.take("checks-wait-for-wifi")
    }

    @Test
    fun onASmallScreenWithTheLargestLettersEveryLineCanBeRead() {
        threeLooks()
        metered = true
        show(letters = 2f)
        listOf(UPLOADS, PICTURES, "👥 News", "🔔 New episodes").forEach {
            compose.assertWordsShowWhole("the line of $it", hasText(it, substring = true))
        }
        TestShots.take("checks-largest-letters")
    }

    private companion object {
        const val WIDTH_DP = 360f
        const val HEIGHT_DP = 640f
        const val UPLOADS = "📥 New uploads for the queue"
        const val PICTURES = "🖼️ Pictures of downloads"
    }
}
