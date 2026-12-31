package com.dewijones92.totum.parts

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseApk
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.browser.BROWSER_TILE_TAG
import com.dewijones92.totum.ui.browser.BrowserTile
import com.dewijones92.totum.ui.library.KidsCornerTile
import com.dewijones92.totum.update.UpdateInstall
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibraryTilePinButtonTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val newestBrowser = Release(
        version = requireNotNull(AppVersion.parse("0.1.7")),
        tag = "browser",
        page = HttpUrl.of("https://example.org/browser"),
        publishedAt = null,
        apk = ReleaseApk(HttpUrl.of("https://example.org/totum-browser-arm64.apk"), 99_385_013),
    )

    @Test
    fun pinButtonsOnLibraryTilesTriggerShortcutPinningSeamAndKeepLongPressWorking() {
        val pinned = mutableListOf<Pair<TotumPart, Boolean>>()
        val container = FakeAppContainer()

        compose.setContent {
            TotumTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalPartHomePinning provides PartHomePinning(
                        canPin = true,
                        pin = PartHomePinner { part, locked ->
                            pinned += part to locked
                            true
                        },
                    ),
                ) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Column(Modifier.statusBarsPadding()) {
                            BrowserTile(
                                isInstalled = true,
                                newer = newestBrowser,
                                install = UpdateInstall.Idle,
                                onOpen = {},
                                onGet = {},
                            )
                            KidsCornerTile(container.kidsCorner, onOpen = {})
                        }
                    }
                }
            }
        }

        compose.onNodeWithTag(partPinButtonTag(TotumPart.BROWSER)).assertIsDisplayed()
        compose.onNodeWithTag(partPinButtonTag(TotumPart.KIDS_CORNER)).assertIsDisplayed()
        TestShots.take("library-tile-pin", withoutToasts = true)

        compose.onNodeWithTag(partPinButtonTag(TotumPart.BROWSER)).performClick()
        compose.waitForIdle()
        assertEquals(listOf(TotumPart.BROWSER to false), pinned)

        compose.onNodeWithTag(partPinButtonTag(TotumPart.KIDS_CORNER)).performClick()
        compose.onNodeWithTag(partHomeTag(TotumPart.KIDS_CORNER)).assertIsDisplayed()
        compose.onNodeWithTag(PART_HOME_LOCKED_TAG).assertIsDisplayed()
        compose.onNodeWithTag(PART_HOME_LOCKED_TAG).performClick()
        compose.waitForIdle()
        assertEquals(listOf(TotumPart.BROWSER to false, TotumPart.KIDS_CORNER to true), pinned)

        compose.onNodeWithTag(BROWSER_TILE_TAG).performTouchInput { longClick() }
        compose.onNodeWithTag(partHomeTag(TotumPart.BROWSER)).assertIsDisplayed()
    }

    @Test
    fun pinButtonsStayHiddenWhenLauncherCannotPinShortcuts() {
        val container = FakeAppContainer()

        compose.setContent {
            TotumTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalPartHomePinning provides PartHomePinning(
                        canPin = false,
                        pin = PartHomePinner { _, _ -> false },
                    ),
                ) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Column(Modifier.statusBarsPadding()) {
                            BrowserTile(
                                isInstalled = true,
                                newer = null,
                                install = UpdateInstall.Idle,
                                onOpen = {},
                                onGet = {},
                            )
                            KidsCornerTile(container.kidsCorner, onOpen = {})
                        }
                    }
                }
            }
        }

        compose.onAllNodesWithTag(partPinButtonTag(TotumPart.BROWSER)).assertCountEquals(0)
        compose.onAllNodesWithTag(partPinButtonTag(TotumPart.KIDS_CORNER)).assertCountEquals(0)
    }
}
