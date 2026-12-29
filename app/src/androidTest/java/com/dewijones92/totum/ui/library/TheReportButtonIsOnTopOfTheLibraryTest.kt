package com.dewijones92.totum.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.diagnostics.HomeReports
import com.dewijones92.totum.diagnostics.NoHomeReports
import com.dewijones92.totum.diagnostics.WaitReason
import com.dewijones92.totum.diagnostics.WaitingReports
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.report.ReportPlace
import com.dewijones92.totum.ui.report.WAITING_REPORTS_TAG
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TheReportButtonIsOnTopOfTheLibraryTest {
    @get:Rule
    val compose = createComposeRule()

    private val waiting = MutableStateFlow(WaitingReports.NONE)
    private val reports = object : HomeReports by NoHomeReports {
        override val waiting = this@TheReportButtonIsOnTopOfTheLibraryTest.waiting
    }
    private val container = FakeAppContainer(homeReports = reports).apply {
        appPreferences.setHomeServer("example.org", "")
        appPreferences.setHomeServerToken("test-token-not-real")
    }

    private val button get() = compose.onNodeWithTag(ReportPlace.LIBRARY.tag)

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun showTheLibrary(size: DpSize, letters: Float = 1f) {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) { Shell(letters) }
        }
        compose.onNodeWithText(text(R.string.destination_library)).performClick()
        compose.waitForIdle()
    }

    @Composable
    private fun Shell(letters: Float) =
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, letters)) {
            TotumTheme(darkTheme = false) { AppShell(container, askForNotifications = {}) }
        }

    private fun itIsFirstAndEasyToHit() {
        val it = hasTestTag(ReportPlace.LIBRARY.tag)
        val list = compose.onNodeWithTag(LIBRARY_LIST_TAG)
        list.onChildAt(0).assert(it or hasAnyDescendant(it))
        button.assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(EASY)
        val across = button.getUnclippedBoundsInRoot().width
        assertTrue("only $across wide", across >= list.getUnclippedBoundsInRoot().width - MARGINS)
    }

    @Test
    fun onAPhoneItIsFirstAndOpensTheSameBoxAsSettings() {
        showTheLibrary(PHONE)
        itIsFirstAndEasyToHit()
        button.assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
        button.assert(hasText(text(R.string.library_report)) and hasText(text(R.string.library_report_line)))
        TestShots.take("library-report-on-top")
        button.performClick()
        compose.onNodeWithTag("diagnostics-note").assertIsDisplayed()
    }

    @Test
    fun onAWideScreenItIsFirst() {
        showTheLibrary(TABLET_SIDEWAYS)
        itIsFirstAndEasyToHit()
        TestShots.take("library-report-on-top-tablet-sideways")
    }

    @Test
    fun withTheLargestLettersItIsFirst() {
        showTheLibrary(PHONE, letters = LARGEST)
        itIsFirstAndEasyToHit()
        TestShots.take("library-report-on-top-largest-letters")
    }

    @Test
    fun withoutAHomeServerItSaysItGoesToGitHub() {
        container.appPreferences.setHomeServerToken("")
        showTheLibrary(PHONE)
        itIsFirstAndEasyToHit()
        button.assert(hasText(text(R.string.report_github_row_summary)))
    }

    @Test
    fun wordsAboutAWaitingReportTakeThePlaceOfItsLineAndNothingBelowMoves() {
        showTheLibrary(PHONE)
        val before = button.getUnclippedBoundsInRoot()
        val statsBefore = compose.onNodeWithText(text(R.string.stats_tile)).getUnclippedBoundsInRoot()

        listOf(null, WaitReason.NO_NETWORK, WaitReason.PI_ERROR).forEach { why ->
            val report = WaitingReports(reports = 1, statesOnly = 0, kb = 9, willSendByItself = true, why = why)
            compose.runOnIdle { waiting.value = report }
            compose.waitForIdle()
            compose.onNodeWithTag(WAITING_REPORTS_TAG, useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText(text(R.string.library_report_line)).assertDoesNotExist()
            assertEquals("the button, $why", before, button.getUnclippedBoundsInRoot())
            val stats = compose.onNodeWithText(text(R.string.stats_tile)).getUnclippedBoundsInRoot()
            assertEquals("Stats, $why", statsBefore, stats)
        }
        TestShots.take("library-report-waiting")
    }

    @Test
    fun underTheKidLockItIsNotThere() {
        showTheLibrary(PHONE)
        compose.runOnIdle { container.kidLock.lock("a test", LockedOver.GAMES) }
        compose.waitForIdle()
        button.assertDoesNotExist()
    }

    private companion object {
        val EASY = 72.dp
        val MARGINS = 40.dp
        const val LARGEST = 2f
        val PHONE = DpSize(411.dp, 880.dp)
        val TABLET_SIDEWAYS = DpSize(1280.dp, 800.dp)
    }
}
