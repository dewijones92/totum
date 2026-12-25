package com.dewijones92.totum.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_PAGE_TAG
import com.dewijones92.totum.ui.library.KIDS_CORNER_TILE_TAG
import org.junit.Rule
import org.junit.Test

class TheKidsCornerIsFurtherDownInLibraryTest {

    @get:Rule
    val compose = createComposeRule()

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @Test
    fun theTopOfLibraryShowsStatsAndTheTileFurtherDownOpensTheGrownUpsPage() {
        compose.setContent { TotumTheme(darkTheme = false) { AppShell(FakeAppContainer()) } }
        openLibrary()
        compose.onNodeWithText(text(R.string.stats_tile)).assertIsDisplayed()
        TestShots.take("library-top")

        compose.onNode(theList).performScrollToNode(hasTestTag(KIDS_CORNER_TILE_TAG))
        compose.onNodeWithTag(KIDS_CORNER_TILE_TAG).assertIsDisplayed()
        TestShots.take("library-kids-corner")

        compose.onNodeWithTag(KIDS_CORNER_TILE_TAG).performClick()
        compose.onNodeWithTag(KIDS_PAGE_TAG).assertIsDisplayed()
    }

    @Test
    fun onAnOrdinaryPhoneTheTopOfLibraryShowsStatsAndDownloads() {
        compose.setContent {
            val screen = LocalWindowInfo.current.containerSize
            val pxPerDp = minOf(screen.width / WIDE_DP, screen.height / HIGH_DP)
            CompositionLocalProvider(LocalDensity provides Density(pxPerDp)) {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.size(WIDE_DP.dp, HIGH_DP.dp)) {
                        TotumTheme(darkTheme = false) { AppShell(FakeAppContainer()) }
                    }
                }
            }
        }
        openLibrary()
        compose.onNodeWithText(text(R.string.stats_tile)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.library_downloads)).assertIsDisplayed()
        TestShots.take("library-top-ordinary-phone")
    }

    private fun openLibrary() {
        compose.onNodeWithText(text(R.string.destination_library)).performClick()
        compose.waitForIdle()
    }

    private val theList
        get() = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
            hasScrollToNodeAction() and hasAnyDescendant(hasText(text(R.string.stats_tile)))

    private companion object {
        const val WIDE_DP = 360f
        const val HIGH_DP = 800f
    }
}
