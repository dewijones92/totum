package com.dewijones92.totum.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.BotBackOff
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.HomeSeverity
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.navigation.TopLevelDestination
import com.dewijones92.totum.polite.Politeness
import com.dewijones92.totum.queue.DownloadRoom
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.BannerVisibility
import com.dewijones92.totum.ui.common.DOWNLOAD_ROOM_BANNER_TAG
import com.dewijones92.totum.ui.common.HOME_PROBLEMS_BANNER_TAG
import com.dewijones92.totum.ui.common.LocalAnimationsHidden
import com.dewijones92.totum.ui.common.PADS_STATUS_BAR_SUFFIX
import com.dewijones92.totum.ui.common.POLITE_BANNER_TAG
import com.dewijones92.totum.ui.common.ShellBanners
import com.dewijones92.totum.ui.common.StatusBanner
import com.dewijones92.totum.ui.common.downloadRoomBannerContent
import com.dewijones92.totum.ui.common.homeProblemsBannerContent
import com.dewijones92.totum.ui.common.padsStatusBarTag
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WarningBannersHideAfterFiveSecondsTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val problems = mutableStateOf<List<HomeProblem>>(emptyList(), neverEqualPolicy())
    private var homeCompositions = 0

    private fun piWarning(apart: Int) = listOf(
        HomeProblem("pi-version", HomeSeverity.WARNING, "⚠️ The Pi runs 0.1.1130, the phone 0.1.1161 ($apart apart)"),
    )

    private fun diskWarning(gb: Int) =
        listOf(HomeProblem("disk", HomeSeverity.WARNING, "⚠️ Only $gb GB free on the Pi"))

    private fun stalledDownload() =
        listOf(HomeProblem("stalled-download", HomeSeverity.WARNING, "⚠️ A download on the Pi is stuck"))

    private fun piBroken() = listOf(HomeProblem("pi", HomeSeverity.BROKEN, "❌ The Pi is not answering"))

    private fun showHomeBanner() {
        composeTestRule.setContent {
            TotumTheme {
                val now = problems.value
                SideEffect { homeCompositions++ }
                StatusBanner(homeProblemsBannerContent(now), HOME_PROBLEMS_BANNER_TAG, padStatusBar = false)
            }
        }
        composeTestRule.mainClock.autoAdvance = false
    }

    private fun showShellBanners(
        container: FakeAppContainer,
        covered: MutableState<Boolean> = mutableStateOf(false),
        banners: BannerVisibility? = null,
    ) {
        composeTestRule.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalAnimationsHidden provides covered.value) {
                    if (banners == null) {
                        ShellBanners(container, TopLevelDestination.Videos)
                    } else {
                        ShellBanners(container, TopLevelDestination.Videos, banners)
                    }
                }
            }
        }
        composeTestRule.mainClock.autoAdvance = false
    }

    private fun padsTheStatusBar() = SemanticsMatcher("carries a $PADS_STATUS_BAR_SUFFIX tag") { node ->
        SemanticsProperties.TestTag in node.config &&
            node.config[SemanticsProperties.TestTag].endsWith(PADS_STATUS_BAR_SUFFIX)
    }

    private fun politeBanner() = composeTestRule.onNodeWithTag(POLITE_BANNER_TAG)

    private fun text(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun showRoomBanner(): MutableState<DownloadRoom?> {
        val room = mutableStateOf<DownloadRoom?>(DownloadRoom(freeBytes = (1.4 * GB).toLong()))
        composeTestRule.setContent {
            TotumTheme {
                StatusBanner(downloadRoomBannerContent(room.value), DOWNLOAD_ROOM_BANNER_TAG, padStatusBar = false)
            }
        }
        composeTestRule.mainClock.autoAdvance = false
        return room
    }

    private fun now(next: List<HomeProblem>) = composeTestRule.runOnUiThread { problems.value = next }

    private fun pass(ms: Long) = composeTestRule.mainClock.advanceTimeBy(ms)

    private fun homeBanner() = composeTestRule.onNodeWithTag(HOME_PROBLEMS_BANNER_TAG)

    private fun slowedDownContainer(room: MutableStateFlow<DownloadRoom?> = MutableStateFlow(null)): FakeAppContainer {
        val container = FakeAppContainer(autoDownloadsPausedForRoom = room)
        container.polite.gate.tooManyRequests("the test", 10 * 60_000L)
        return container
    }

    private var sleptMs = 0L

    private fun wall(): Long = WALL_START_MS + composeTestRule.mainClock.currentTime + sleptMs

    private fun deepSleep(ms: Long) {
        sleptMs += ms
    }

    private fun timedContainer() = FakeAppContainer(
        polite = Politeness(PoliteGate(now = ::wall), BotBackOff(::wall), now = ::wall),
    )

    private fun openShellBannersWhen(container: FakeAppContainer, open: MutableState<Boolean>) {
        composeTestRule.setContent {
            TotumTheme { if (open.value) ShellBanners(container, TopLevelDestination.Videos) }
        }
        composeTestRule.mainClock.autoAdvance = false
    }

    private fun slowDownLeftMs(container: FakeAppContainer) = container.polite.gate.slowDown.value!!.untilMs - wall()

    private fun botBackOffLeftMs(container: FakeAppContainer) = container.polite.botBackOff.until.value!! - wall()

    private fun shownThenHiddenAfterOpening(open: MutableState<Boolean>) {
        pass(7_000)
        composeTestRule.runOnUiThread { open.value = true }
        pass(1_000)
        politeBanner().assertIsDisplayed()
        pass(5_000)
        politeBanner().assertDoesNotExist()
    }

    @Test
    fun aSlowDownThatEndsAndIsRenewedASecondLaterShowsAgain() {
        val container = timedContainer()
        val open = mutableStateOf(false)
        openShellBannersWhen(container, open)
        container.polite.gate.tooManyRequests("the test", 60_000L)
        shownThenHiddenAfterOpening(open)

        pass(slowDownLeftMs(container) + 1_000)
        container.polite.gate.tooManyRequests("the test, again", 60_000L)
        pass(1_000)

        politeBanner().assertIsDisplayed()
    }

    @Test
    fun aSlowDownRenewedBeforeItEndsStaysHidden() {
        val container = timedContainer()
        val open = mutableStateOf(false)
        openShellBannersWhen(container, open)
        container.polite.gate.tooManyRequests("the test", 60_000L)
        shownThenHiddenAfterOpening(open)

        pass(slowDownLeftMs(container) - 5_000)
        container.polite.gate.tooManyRequests("another call", 60_000L)
        pass(10_000)

        politeBanner().assertDoesNotExist()
    }

    @Test
    fun aBotBackOffThatEndsAndIsRenewedASecondLaterShowsAgain() {
        val container = timedContainer()
        val open = mutableStateOf(false)
        openShellBannersWhen(container, open)
        container.polite.botBackOff.refused("the test")
        shownThenHiddenAfterOpening(open)

        pass(botBackOffLeftMs(container) + 1_000)
        container.polite.botBackOff.refused("the test, again")
        pass(1_000)

        politeBanner().assertIsDisplayed()
    }

    @Test
    fun aSlowDownThatEndsInDeepSleepAndIsRenewedBeforeItsWatcherWakesShowsAgain() {
        val container = timedContainer()
        val open = mutableStateOf(false)
        openShellBannersWhen(container, open)
        container.polite.gate.tooManyRequests("the test", 60_000L)
        shownThenHiddenAfterOpening(open)

        deepSleep(slowDownLeftMs(container) + 1_000)
        container.polite.gate.tooManyRequests("the test, after the sleep", 60_000L)
        pass(1_000)

        politeBanner().assertIsDisplayed()
    }

    @Test
    fun aBotBackOffThatEndsInDeepSleepAndComesBackBeforeItsWatcherWakesShowsAgain() {
        val container = timedContainer()
        val open = mutableStateOf(false)
        openShellBannersWhen(container, open)
        container.polite.botBackOff.refused("the test")
        shownThenHiddenAfterOpening(open)

        deepSleep(botBackOffLeftMs(container) + 1_000)
        container.polite.botBackOff.refused("the test, after the sleep")
        pass(1_000)

        politeBanner().assertIsDisplayed()
    }

    @Test
    fun aBotCheckDuringABotBackOffKeepsItHidden() {
        val container = timedContainer()
        val open = mutableStateOf(false)
        openShellBannersWhen(container, open)
        container.polite.botBackOff.refused("the test")
        shownThenHiddenAfterOpening(open)

        pass(botBackOffLeftMs(container) - 5_000)
        container.polite.botBackOff.refused("another call")
        pass(1_000)

        politeBanner().assertDoesNotExist()
    }

    @Test
    fun aYellowBannerIsShownThenGoneAfterFiveSeconds() {
        val container = slowedDownContainer()
        composeTestRule.setContent { TotumTheme { ShellBanners(container, TopLevelDestination.Videos) } }
        composeTestRule.mainClock.autoAdvance = false

        pass(1_000)
        composeTestRule.onNodeWithTag(POLITE_BANNER_TAG).assertIsDisplayed()
        pass(3_000)
        composeTestRule.onNodeWithTag(POLITE_BANNER_TAG).assertIsDisplayed()
        pass(2_000)
        composeTestRule.onNodeWithTag(POLITE_BANNER_TAG).assertDoesNotExist()
    }

    @Test
    fun aRedBannerIsStillThereAfterFiveSeconds() {
        problems.value = piBroken()
        showHomeBanner()

        pass(1_000)
        homeBanner().assertIsDisplayed()
        pass(30_000)
        homeBanner().assertIsDisplayed()
    }

    @Test
    fun aNewProblemComesBackForFiveSecondsMore() {
        problems.value = piWarning(apart = 31)
        showHomeBanner()
        pass(1_000)
        homeBanner().assertIsDisplayed()
        pass(5_000)
        homeBanner().assertDoesNotExist()

        now(piWarning(apart = 31) + diskWarning(gb = 9))
        pass(1_000)
        homeBanner().assertIsDisplayed()
        pass(5_000)
        homeBanner().assertDoesNotExist()
    }

    @Test
    fun aNumberChangingInTheSameProblemKeepsItHidden() {
        problems.value = piWarning(apart = 31)
        showHomeBanner()
        pass(6_000)
        homeBanner().assertDoesNotExist()

        now(piWarning(apart = 32))
        pass(1_000)

        homeBanner().assertDoesNotExist()
    }

    @Test
    fun theRoomBannerStaysHiddenWhenItsFreeSpaceChangesAfterItHid() {
        val room = showRoomBanner()
        pass(6_000)
        composeTestRule.onNodeWithTag(DOWNLOAD_ROOM_BANNER_TAG).assertDoesNotExist()

        composeTestRule.runOnUiThread { room.value = DownloadRoom(freeBytes = (1.3 * GB).toLong()) }
        pass(1_000)

        composeTestRule.onNodeWithTag(DOWNLOAD_ROOM_BANNER_TAG).assertDoesNotExist()
    }

    @Test
    fun theRoomBannerShowsNewFreeSpaceWhileUpAndStillHidesFiveSecondsAfterItAppeared() {
        val room = showRoomBanner()
        pass(2_000)

        composeTestRule.runOnUiThread { room.value = DownloadRoom(freeBytes = (1.3 * GB).toLong()) }
        pass(1_000)
        composeTestRule.onNodeWithText("⚠️ Automatic downloads paused: 1.3\u00A0GB free, needs 2\u00A0GB")
            .assertIsDisplayed()
        pass(1_500)
        composeTestRule.onNodeWithTag(DOWNLOAD_ROOM_BANNER_TAG).assertIsDisplayed()

        pass(1_500)
        composeTestRule.onNodeWithTag(DOWNLOAD_ROOM_BANNER_TAG).assertDoesNotExist()
    }

    @Test
    fun theSameMessageRebuiltStaysHidden() {
        problems.value = piWarning(apart = 31)
        showHomeBanner()
        pass(6_000)
        homeBanner().assertDoesNotExist()
        val compositionsBefore = homeCompositions

        now(piWarning(apart = 31))
        pass(1_000)

        assertTrue(
            "an equal but new list was composed again, so the banner really was rebuilt",
            homeCompositions > compositionsBefore,
        )
        homeBanner().assertDoesNotExist()
    }

    @Test
    fun aProblemGoingAwayDoesNotBringAHiddenBannerBack() {
        problems.value = piWarning(apart = 31) + stalledDownload()
        showHomeBanner()
        pass(6_000)
        homeBanner().assertDoesNotExist()

        now(piWarning(apart = 31))
        pass(1_000)

        homeBanner().assertDoesNotExist()
    }

    @Test
    fun aYellowBannerThatAppearsUnderThePlayerIsGivenItsFiveSecondsWhenUncovered() {
        val covered = mutableStateOf(true)
        showShellBanners(slowedDownContainer(), covered)
        pass(10_000)
        politeBanner().assertExists()

        composeTestRule.runOnUiThread { covered.value = false }
        pass(4_000)
        politeBanner().assertIsDisplayed()
        pass(2_000)
        politeBanner().assertDoesNotExist()
    }

    @Test
    fun coveringTheShellPausesTheFiveSecondsAndUncoveringResumesThem() {
        val covered = mutableStateOf(false)
        val banners = BannerVisibility(elapsedClock = { composeTestRule.mainClock.currentTime })
        showShellBanners(slowedDownContainer(), covered, banners)
        pass(2_000)

        composeTestRule.runOnUiThread { covered.value = true }
        pass(10_000)
        politeBanner().assertExists()
        composeTestRule.runOnUiThread { covered.value = false }
        pass(2_000)
        politeBanner().assertIsDisplayed()

        pass(2_000)
        politeBanner().assertDoesNotExist()
    }

    @Test
    fun partwayThroughAHidingBannersExitOnlyItPadsTheStatusBar() {
        val room = MutableStateFlow<DownloadRoom?>(null)
        showShellBanners(slowedDownContainer(room))
        pass(3_000)
        composeTestRule.runOnUiThread { room.value = DownloadRoom(freeBytes = (1.4 * GB).toLong()) }
        pass(2_150)

        composeTestRule.onAllNodes(padsTheStatusBar(), useUnmergedTree = true).assertCountEquals(1)
        composeTestRule.onNodeWithTag(padsStatusBarTag(POLITE_BANNER_TAG), useUnmergedTree = true).assertExists()

        pass(1_500)
        politeBanner().assertDoesNotExist()
        composeTestRule.onAllNodes(padsTheStatusBar(), useUnmergedTree = true).assertCountEquals(1)
        composeTestRule.onNodeWithTag(padsStatusBarTag(DOWNLOAD_ROOM_BANNER_TAG), useUnmergedTree = true).assertExists()
    }

    @Test
    fun aBannerThatGoesAwayAndComesBackWithTheSameTextIsShownAgain() {
        problems.value = piWarning(apart = 31)
        showHomeBanner()
        pass(6_000)
        homeBanner().assertDoesNotExist()

        now(emptyList())
        pass(1_000)
        now(piWarning(apart = 31))
        pass(1_000)

        homeBanner().assertIsDisplayed()
    }

    @Test
    fun aPauseForRoomThatEndsAndReturnsInTheBackgroundShowsAgainForFiveSeconds() {
        val room = MutableStateFlow<DownloadRoom?>(DownloadRoom(freeBytes = (1.4 * GB).toLong()))
        val container = FakeAppContainer(autoDownloadsPausedForRoom = room)
        val app = AppLifecycle()
        composeTestRule.runOnUiThread { app.lifecycle.currentState = Lifecycle.State.RESUMED }
        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides app) {
                TotumTheme { ShellBanners(container, TopLevelDestination.Videos) }
            }
        }
        composeTestRule.mainClock.autoAdvance = false
        val roomBanner = composeTestRule.onNodeWithTag(DOWNLOAD_ROOM_BANNER_TAG)
        pass(1_000)
        roomBanner.assertIsDisplayed()
        pass(5_000)
        roomBanner.assertDoesNotExist()

        composeTestRule.runOnUiThread { app.lifecycle.currentState = Lifecycle.State.CREATED }
        pass(1_000)
        composeTestRule.runOnUiThread { room.value = null }
        pass(1_000)
        composeTestRule.runOnUiThread { room.value = DownloadRoom(freeBytes = (1.2 * GB).toLong()) }
        pass(1_000)
        composeTestRule.runOnUiThread { app.lifecycle.currentState = Lifecycle.State.RESUMED }

        pass(1_000)
        roomBanner.assertIsDisplayed()
        pass(5_000)
        roomBanner.assertDoesNotExist()
    }

    private class AppLifecycle : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    @Test
    fun aWarningThatTurnsRedIsShownAndStays() {
        problems.value = piWarning(apart = 31)
        showHomeBanner()
        pass(6_000)
        homeBanner().assertDoesNotExist()

        now(listOf(HomeProblem("pi-version", HomeSeverity.BROKEN, piWarning(apart = 31).single().text)))
        pass(1_000)
        homeBanner().assertIsDisplayed()
        pass(30_000)
        homeBanner().assertIsDisplayed()
    }

    @Test
    fun aTabSwitchOrAPictureInPictureRoundTripInTheAppShellDoesNotBringAHiddenWarningBack() {
        val container = slowedDownContainer()
        composeTestRule.setContent { TotumTheme { AppShell(container, askForNotifications = {}) } }
        composeTestRule.mainClock.autoAdvance = false
        val podcastsTab = composeTestRule.onNode(
            hasText(text(R.string.destination_podcasts)) and
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab),
        )
        pass(1_000)
        politeBanner().assertIsDisplayed()
        pass(5_000)
        politeBanner().assertDoesNotExist()

        podcastsTab.performClick()
        pass(1_000)
        podcastsTab.assertIsSelected()
        politeBanner().assertDoesNotExist()

        pictureInPicture(true)
        pass(1_000)
        podcastsTab.assertDoesNotExist()
        pictureInPicture(false)
        pass(1_000)
        podcastsTab.assertIsSelected()

        politeBanner().assertDoesNotExist()
    }

    @Test
    fun aHiddenWarningWhoseProblemEndsAndReturnsDuringPictureInPictureShowsAgainOnReturn() {
        val room = MutableStateFlow<DownloadRoom?>(DownloadRoom(freeBytes = (1.4 * GB).toLong()))
        val container = slowedDownContainer(room)
        composeTestRule.setContent { TotumTheme { AppShell(container, askForNotifications = {}) } }
        composeTestRule.mainClock.autoAdvance = false
        val roomBanner = composeTestRule.onNodeWithTag(DOWNLOAD_ROOM_BANNER_TAG)
        pass(1_000)
        roomBanner.assertIsDisplayed()
        pass(5_000)
        roomBanner.assertDoesNotExist()
        politeBanner().assertDoesNotExist()

        pictureInPicture(true)
        pass(1_000)
        composeTestRule.runOnUiThread { room.value = null }
        pass(1_000)
        composeTestRule.runOnUiThread { room.value = DownloadRoom(freeBytes = (1.2 * GB).toLong()) }
        pass(1_000)
        pictureInPicture(false)
        pass(1_000)

        roomBanner.assertIsDisplayed()
        politeBanner().assertDoesNotExist()
    }

    private fun pictureInPicture(on: Boolean) {
        val activity = composeTestRule.activity
        composeTestRule.runOnUiThread { activity.onPictureInPictureModeChanged(on, activity.resources.configuration) }
    }

    @Test
    fun theStatusBarPaddingMovesDownToTheNextBannerWhenTheFirstHides() {
        val room = MutableStateFlow<DownloadRoom?>(null)
        val container = slowedDownContainer(room)
        composeTestRule.setContent { TotumTheme { ShellBanners(container, TopLevelDestination.Videos) } }
        composeTestRule.mainClock.autoAdvance = false
        pass(3_000)
        composeTestRule.runOnUiThread { room.value = DownloadRoom(freeBytes = 1_400_000_000L) }
        pass(1_000)

        composeTestRule.onNodeWithTag(POLITE_BANNER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(DOWNLOAD_ROOM_BANNER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(padsStatusBarTag(POLITE_BANNER_TAG), useUnmergedTree = true).assertExists()
        composeTestRule.onNodeWithTag(padsStatusBarTag(DOWNLOAD_ROOM_BANNER_TAG), useUnmergedTree = true)
            .assertDoesNotExist()

        pass(2_500)

        composeTestRule.onNodeWithTag(POLITE_BANNER_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(DOWNLOAD_ROOM_BANNER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(padsStatusBarTag(DOWNLOAD_ROOM_BANNER_TAG), useUnmergedTree = true).assertExists()
    }

    @Test
    fun aRewordedHiddenBannerLeavesTheStatusBarPaddingWithTheNextBanner() {
        val room = MutableStateFlow<DownloadRoom?>(null)
        val container = slowedDownContainer(room)
        composeTestRule.setContent { TotumTheme { ShellBanners(container, TopLevelDestination.Videos) } }
        composeTestRule.mainClock.autoAdvance = false
        pass(3_000)
        composeTestRule.runOnUiThread { room.value = DownloadRoom(freeBytes = (1.4 * GB).toLong()) }
        pass(2_500)
        composeTestRule.onNodeWithTag(POLITE_BANNER_TAG).assertDoesNotExist()

        container.polite.gate.tooManyRequests("another call", 60 * 60_000L)
        pass(1_000)

        composeTestRule.onNodeWithTag(POLITE_BANNER_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(DOWNLOAD_ROOM_BANNER_TAG).assertIsDisplayed()
        composeTestRule.onNodeWithTag(padsStatusBarTag(DOWNLOAD_ROOM_BANNER_TAG), useUnmergedTree = true).assertExists()
    }

    private companion object {
        const val GB = 1_000_000_000.0
        const val WALL_START_MS = 1_800_000_000_000L
    }
}
