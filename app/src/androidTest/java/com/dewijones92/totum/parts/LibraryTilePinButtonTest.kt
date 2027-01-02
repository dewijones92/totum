package com.dewijones92.totum.parts

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseApk
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.kidlock.InMemoryKidTvStore
import com.dewijones92.totum.kidlock.KidTv
import com.dewijones92.totum.kidlock.KidTvPorts
import com.dewijones92.totum.kidlock.TvConnection
import com.dewijones92.totum.kidlock.TvConnector
import com.dewijones92.totum.pins.PinPlayed
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.treat.InMemoryTreatStore
import com.dewijones92.totum.treat.Treat
import com.dewijones92.totum.treat.TreatContentResult
import com.dewijones92.totum.treat.TreatLook
import com.dewijones92.totum.treat.TreatPorts
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.browser.BROWSER_TILE_TAG
import com.dewijones92.totum.ui.browser.BrowserTile
import com.dewijones92.totum.ui.library.DownloadsCard
import com.dewijones92.totum.ui.library.DownloadsSummary
import com.dewijones92.totum.ui.library.KidTvTile
import com.dewijones92.totum.ui.library.KidsCornerTile
import com.dewijones92.totum.ui.library.TreatTile
import com.dewijones92.totum.ui.mainThreadScope
import com.dewijones92.totum.update.UpdateInstall
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibraryTilePinButtonTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val scope = mainThreadScope()

    @After
    fun tearDown() = scope.cancel()

    private val newestBrowser = Release(
        version = requireNotNull(AppVersion.parse("0.1.7")),
        tag = "browser",
        page = HttpUrl.of("https://example.org/browser"),
        publishedAt = null,
        apk = ReleaseApk(HttpUrl.of("https://example.org/totum-browser-arm64.apk"), 99_385_013),
    )

    private fun containerWithTiles(): AppContainer {
        val base = FakeAppContainer(applicationScope = scope)
        val kidTv = KidTv(
            store = InMemoryKidTvStore(),
            pins = { emptyList() },
            ports = KidTvPorts(
                connector = object : TvConnector {
                    override fun scan() = emptyFlow<List<String>>()
                    override suspend fun connect(tvName: String) = TvConnection.Failed("unused")
                    override fun isOn(tvName: String) = false
                },
                castDevice = MutableStateFlow(null),
                play = { PinPlayed.Failed("unused") },
                pause = {},
                endCast = {},
                startingLabel = { title, tv -> "$title on $tv" },
            ),
            lock = base.kidLock,
            operations = null,
            scope = scope,
        )
        val treat = Treat(
            store = InMemoryTreatStore(),
            pins = { emptyList() },
            ports = TreatPorts(
                targets = MutableStateFlow(emptyList()),
                fadeSeconds = { 0 },
                content = { TreatContentResult.Failed("unused") },
                play = { _, _, _ -> HomeAnswer.No("unused") },
                look = { TreatLook(answered = false, state = null) },
                awaitStarted = { null },
                arm = { _, _ -> HomeAnswer.No("unused") },
                stopNow = { HomeAnswer.No("unused") },
                subject = { title, tv -> "$title on $tv" },
                detail = { minutes, _ -> "$minutes min" },
                checking = { "checking" },
            ),
            operations = null,
            scope = scope,
        )
        return object : AppContainer by base {
            override val kidTv: KidTv = kidTv
            override val treat: Treat = treat
        }
    }

    private fun setLibraryTiles(
        container: AppContainer,
        canPin: Boolean,
        newer: Release?,
        onPin: (TotumPart, Boolean) -> Boolean,
    ) {
        compose.setContent {
            TotumTheme(darkTheme = false) {
                CompositionLocalProvider(
                    LocalPartHomePinning provides PartHomePinning(
                        canPin = canPin,
                        pin = PartHomePinner(onPin),
                    ),
                ) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Column(Modifier.statusBarsPadding().verticalScroll(rememberScrollState())) {
                            BrowserTile(
                                isInstalled = true,
                                newer = newer,
                                install = UpdateInstall.Idle,
                                onOpen = {},
                                onGet = {},
                            )
                            DownloadsCard(DownloadsSummary(onPhone = DOWNLOADS_COUNT), onOpen = {})
                            KidsCornerTile(container.kidsCorner, onOpen = {})
                            KidTvTile(container, onSetUp = {})
                            TreatTile(container)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun pinButtonsOnLibraryTilesTriggerShortcutPinningSeamAndKeepLongPressWorking() {
        val pinned = mutableListOf<Pair<TotumPart, Boolean>>()
        val container = containerWithTiles()
        setLibraryTiles(container, canPin = true, newer = newestBrowser) { part, locked ->
            pinned += part to locked
            true
        }

        ALL_PINNABLE_TILES.forEach { part ->
            compose.onNodeWithTag(partPinButtonTag(part)).assertIsDisplayed()
        }
        TestShots.take("library-tile-pin", withoutToasts = true)

        listOf(TotumPart.BROWSER, TotumPart.DOWNLOADS, TotumPart.KID_TV, TotumPart.TREAT).forEach { part ->
            compose.onNodeWithTag(partPinButtonTag(part)).performScrollTo().performClick()
            compose.waitForIdle()
        }
        compose.onNodeWithTag(partPinButtonTag(TotumPart.KIDS_CORNER)).performScrollTo().performClick()
        compose.onNodeWithTag(partHomeTag(TotumPart.KIDS_CORNER)).assertIsDisplayed()
        compose.onNodeWithTag(PART_HOME_LOCKED_TAG).assertIsDisplayed()
        compose.onNodeWithTag(PART_HOME_LOCKED_TAG).performClick()
        compose.waitForIdle()

        assertEquals(
            listOf(
                TotumPart.BROWSER to false,
                TotumPart.DOWNLOADS to false,
                TotumPart.KID_TV to false,
                TotumPart.TREAT to false,
                TotumPart.KIDS_CORNER to true,
            ),
            pinned,
        )

        compose.onNodeWithTag(BROWSER_TILE_TAG).performScrollTo().performTouchInput { longClick() }
        compose.onNodeWithTag(partHomeTag(TotumPart.BROWSER)).assertIsDisplayed()
    }

    @Test
    fun pinButtonsStayHiddenWhenLauncherCannotPinShortcuts() {
        val container = containerWithTiles()
        setLibraryTiles(container, canPin = false, newer = null) { _, _ -> false }

        ALL_PINNABLE_TILES.forEach { part ->
            compose.onAllNodesWithTag(partPinButtonTag(part)).assertCountEquals(0)
        }
    }

    private companion object {
        const val DOWNLOADS_COUNT = 3
        val ALL_PINNABLE_TILES = listOf(
            TotumPart.BROWSER,
            TotumPart.DOWNLOADS,
            TotumPart.KIDS_CORNER,
            TotumPart.KID_TV,
            TotumPart.TREAT,
        )
    }
}
