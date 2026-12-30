package com.dewijones92.totum.ui.browser

import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseApk
import com.dewijones92.totum.parts.PartPlace
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.library.LibraryHub
import com.dewijones92.totum.ui.library.PartIcon
import com.dewijones92.totum.update.UpdateInstall
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TheBrowserIsOfferedInTheLibraryTest {

    @get:Rule
    val compose = createComposeRule()

    private val newest = Release(
        version = requireNotNull(AppVersion.parse("0.1.7")),
        tag = "browser",
        page = HttpUrl.of("https://example.org/browser"),
        publishedAt = null,
        apk = ReleaseApk(HttpUrl.of("https://example.org/totum-browser-arm64.apk"), 99_385_013),
    )
    private val libraryParts = TotumPart.entries.filter { it.place == PartPlace.GRID }.map { PartIcon(it) }
    private var isInstalled by mutableStateOf(false)
    private var newer by mutableStateOf<Release?>(newest)
    private var install by mutableStateOf<UpdateInstall>(UpdateInstall.Idle)
    private val taps = mutableListOf<String>()

    private fun show() = compose.setContent {
        TotumTheme {
            Surface(color = MaterialTheme.colorScheme.background) {
                LibraryHub(
                    parts = libraryParts,
                    onOpenPart = {},
                    modifier = Modifier.statusBarsPadding(),
                    buttons = {
                        BrowserTile(isInstalled, newer, install, onOpen = { taps += "open" }, onGet = { taps += "get" })
                    },
                )
            }
        }
    }

    private fun says(words: String) = compose.onNodeWithText(words, substring = true).assertIsDisplayed()

    private fun tap() = compose.onNodeWithTag(BROWSER_TILE_TAG).performClick()

    @Test
    fun itIsFetchedWithItsSizeThenInstalledThenOpened() {
        show()
        says("about 99\u00A0MB")
        TestShots.take("browser-tile-offered")
        tap()
        install = UpdateInstall.Downloading(newest, 40)
        says("40%")
        install = UpdateInstall.Ready(newest)
        says("Tap to install it")
        tap()
        install = UpdateInstall.Idle
        newer = null
        isInstalled = true
        says("Tap to open")
        tap()
        assertEquals(listOf("get", "get", "open"), taps)
    }

    @Test
    fun aNewerOneIsOfferedBesideOpening() {
        isInstalled = true
        show()
        says("closes holes")
        TestShots.take("browser-tile-newer")
        compose.onNodeWithText("0.1.7", substring = true).performClick()
        tap()
        assertEquals(listOf("get", "open"), taps)
    }

    @Test
    fun whatWentWrongIsSaidAndSoIsThatThereIsNone() {
        install = UpdateInstall.Failed(newest, "the line was cut")
        show()
        says("the line was cut")
        install = UpdateInstall.Failed(newest, "a newer one", isBeingReplaced = true)
        says("Try again in a few minutes")
        install = UpdateInstall.Idle
        newer = null
        says("no browser to get")
    }
}
