package com.dewijones92.totum.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.targets.InMemoryTargetColours
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.cast.LocalNearbyDevices
import com.dewijones92.totum.ui.common.LocalExpandPlayer
import com.dewijones92.totum.ui.queue.ADD_BROWSER_HOW_TAG
import com.dewijones92.totum.ui.queue.ADD_BROWSER_TAG
import com.dewijones92.totum.ui.queue.CHIPS_MORE_TAG
import com.dewijones92.totum.ui.queue.CHIP_DOT_TAG
import com.dewijones92.totum.ui.queue.NEARBY_CHIP_TAG
import com.dewijones92.totum.ui.queue.PLAY_ON_OPTION_PREFIX
import com.dewijones92.totum.ui.queue.SWATCH_TAG_PREFIX
import com.dewijones92.totum.ui.queue.TargetChips
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TargetChipsTest {

    @get:Rule
    val compose = createComposeRule()

    private val scope = mainThreadScope()

    @After
    fun stop() = scope.cancel()

    private fun text(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private class Pi(var targets: List<TargetState>, var address: String? = null) : TargetsApi {
        val controlled = mutableListOf<Pair<String, TargetAction>>()
        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(targets, address))
        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            controlled += id to control.action
            return HomeAnswer.No("unused")
        }
    }

    private val queued = BackupItem("a", "feed", "Blonk", contentKind = "STANDARD", playbackType = "AUDIO")
    private val tv = TargetState(Target("lg-tv", "LG TV", TargetKind.TV), entries = listOf(TargetEntry(queued)))
    private val soundbar = TargetState(Target("bar", "Soundbar", TargetKind.SPEAKER))

    private fun repository(vararg states: TargetState) = repository(Pi(states.toList()))

    private var phonePicks = 0

    private fun repository(pi: Pi) = TargetsRepository(
        pi,
        { Requester("me", "My phone") },
        InMemoryTargetColours(),
        scope,
        phonePicked = { phonePicks++ },
    )

    private fun show(targets: TargetsRepository) {
        compose.setContent { TotumTheme { TargetChips(targets) } }
        compose.waitUntil(WAIT_MS) { targets.options.value.size > 1 }
        compose.waitForIdle()
    }

    @Test
    fun aTargetWithAQueueGetsAChipAndTheIdleOnesWaitUnderMore() {
        show(repository(tv, soundbar))

        compose.onNodeWithText(text(R.string.target_chip_phone)).assertIsDisplayed()
        compose.onNodeWithText("📺 LG TV").assertIsDisplayed()
        compose.onNodeWithText(text(R.string.target_chip_more)).assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("🔈 Soundbar").fetchSemanticsNodes().size)
    }

    @Test
    fun theChipsStartOnThePhoneAndATapMovesTheSelection() {
        val repo = repository(tv, soundbar)
        show(repo)
        compose.onNodeWithText(text(R.string.target_chip_phone)).assertIsSelected()

        compose.onNodeWithText("📺 LG TV").performClick()
        compose.waitForIdle()

        assertEquals("lg-tv", repo.selected.value)
        compose.onNodeWithText("📺 LG TV").assertIsSelected()
        assertEquals(0, phonePicks)
        compose.onNodeWithText(text(R.string.target_chip_phone)).performClick()
        compose.waitForIdle()
        assertNull(repo.selected.value)
        assertEquals("a start on a TV must hear of it", 1, phonePicks)
    }

    @Test
    fun anIdleTargetIsPickedFromMoreAndThenHasItsOwnChip() {
        val repo = repository(tv, soundbar)
        show(repo)

        compose.onNodeWithText(text(R.string.target_chip_more)).performClick()
        compose.onNodeWithText("🔈 Soundbar").performClick()
        compose.waitForIdle()

        assertEquals("bar", repo.selected.value)
        compose.onNodeWithText("🔈 Soundbar").assertIsSelected()
    }

    @Test
    fun pickingASleepingDeviceFromMoreWakesItAndOneSwitchedOnByHandIsNotWoken() {
        val sleepingTv = TargetState(Target("lg-tv", "LG TV", TargetKind.TV), power = TargetPower.ASLEEP)
        val mic = TargetState(
            Target("mic", "Soundmic", TargetKind.SPEAKER),
            power = TargetPower.ASLEEP,
            switchedOnByHand = true,
        )
        val pi = Pi(listOf(sleepingTv, mic))
        val repo = repository(pi)
        show(repo)
        compose.onNodeWithText(text(R.string.target_chip_more)).performClick()

        compose.onNodeWithText("💤 Off · picking it switches it on").assertIsDisplayed()
        compose.onNodeWithText("🔌 Off · switch it on by hand").assertIsDisplayed()
        compose.onNodeWithTag(PLAY_ON_OPTION_PREFIX + "lg-tv").performClick()
        compose.waitUntil(WAIT_MS) { pi.controlled.isNotEmpty() && repo.selected.value == "lg-tv" }
        assertEquals(listOf("lg-tv" to TargetAction.WAKE), pi.controlled)

        compose.onNodeWithText(text(R.string.target_chip_more)).performClick()
        compose.onNodeWithTag(PLAY_ON_OPTION_PREFIX + "mic").performClick()
        compose.waitUntil(WAIT_MS) { repo.selected.value == "mic" }
        assertEquals(1, pi.controlled.size)
    }

    @Test
    fun theAddressToTypeIntoABrowserIsUnderMoreEvenWithNoDeviceListed() {
        val repo = repository(Pi(emptyList(), address = "192.168.0.5:8771"))
        compose.setContent { TotumTheme { TargetChips(repo) } }
        compose.waitUntil(WAIT_MS) { repo.browserAddress.value != null }
        compose.waitForIdle()

        compose.onNodeWithText(text(R.string.target_chip_phone)).assertIsDisplayed()
        compose.onNodeWithText(text(R.string.target_chip_more)).performClick()
        compose.onNodeWithTag(ADD_BROWSER_TAG).performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(ADD_BROWSER_HOW_TAG).assertIsDisplayed()
        compose.onNodeWithText("192.168.0.5:8771", substring = true).assertIsDisplayed()
    }

    @Test
    fun aDeviceChipHasADotForItsConnectionAndThePhoneChipHasNone() {
        val tvLinked = tv.copy(linked = true)
        show(repository(tvLinked, soundbar))

        compose.onNodeWithText("📺 LG TV").assertIsDisplayed()
        assertEquals(1, compose.onAllNodesWithTag(CHIP_DOT_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
        TestShots.take("target-chips")
    }

    @Test
    fun aLongPressOnAChipOffersItsColoursAtAFingerSizeAndPicksOne() {
        val repo = repository(tv, soundbar)
        show(repo)

        compose.onNodeWithText("📺 LG TV").performTouchInput { longClick() }
        compose.waitForIdle()
        val density = compose.density.density
        TargetColours.palette.indices.forEach { index ->
            val box = compose.onNodeWithTag(SWATCH_TAG_PREFIX + index).fetchSemanticsNode().boundsInRoot
            assertTrue("swatch $index is ${box.width / density}dp", box.width / density >= MIN_SWATCH_DP)
        }
        val pick = TargetColours.palette.last()
        compose.onNodeWithTag(SWATCH_TAG_PREFIX + TargetColours.palette.lastIndex).performClick()
        compose.waitForIdle()

        assertEquals(pick, repo.colours.value["lg-tv"])
        assertEquals("a long press does not also select the chip", null, repo.selected.value)
    }

    @Test
    fun whenThereAreMoreChipsThanFitARowShowsThereIsMoreToScrollTo() {
        val many = (1..8).map {
            TargetState(
                Target("d$it", "Device number $it", TargetKind.SPEAKER),
                entries = tv.entries
            )
        }
        show(repository(*many.toTypedArray()))

        val hint = compose.onNodeWithTag(CHIPS_MORE_TAG).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "the hint is ${hint.height / compose.density.density}dp tall",
            hint.height / compose.density.density < MAX_ROW_DP
        )
    }

    @Test
    fun withNoTargetsThereAreNoChipsAtAll() {
        val repo = repository()
        compose.setContent { TotumTheme { TargetChips(repo) } }
        compose.waitForIdle()
        Thread.sleep(SETTLE_MS)

        assertEquals(0, compose.onAllNodesWithText(text(R.string.target_chip_phone)).fetchSemanticsNodes().size)
    }

    private fun showWithNearby(repo: TargetsRepository, container: FakeAppContainer, openPlayer: () -> Unit = {}) {
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(
                    LocalNearbyDevices provides container.nearbyDevices,
                    LocalExpandPlayer provides openPlayer,
                ) { TargetChips(repo) }
            }
        }
        compose.waitUntil(WAIT_MS) { repo.options.value.size > 1 }
        compose.waitForIdle()
    }

    private fun nearby(name: String) = DiscoveredDevice(name, name, "tv.example", 1, DiscoveredProtocol.DLNA)

    @Test
    fun theNearbyDeviceInUseHasItsOwnChipThatSaysWhoseQueueItPlays() {
        val container = FakeAppContainer()
        val control = container.playbackController as FakePlaybackController
        val repo = repository(tv, soundbar)
        var opened = 0
        showWithNearby(repo, container) { opened++ }
        compose.onNodeWithTag(NEARBY_CHIP_TAG).assertDoesNotExist()

        compose.runOnIdle { control.nearbyAnswers(nearby("A test TV")) }
        compose.waitForIdle()

        compose.onNodeWithText("📺 A test TV").assertIsDisplayed()
        compose.onNodeWithText("▶️ Plays ${DeviceWord.thisDevice}'s queue", substring = true).assertIsDisplayed()
        TestShots.take("target-chips-nearby-in-use")
        compose.onNodeWithTag(NEARBY_CHIP_TAG).performClick()
        assertEquals("this phone's queue is shown, so the tap opens the player", 1, opened)

        compose.onNodeWithText("📺 LG TV").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("lg-tv", repo.selected.value)
        compose.onNodeWithTag(NEARBY_CHIP_TAG).performScrollTo().performClick()
        compose.waitForIdle()
        assertNull("from another device's queue it goes back to this one's", repo.selected.value)
        assertEquals(1, opened)
    }

    @Test
    fun nearbyDevicesAreCountedOnTheChipThatOffersThem() {
        val container = FakeAppContainer()
        showWithNearby(repository(tv, soundbar), container)
        compose.onNodeWithText(text(R.string.target_chip_more)).assertIsDisplayed()

        compose.runOnIdle { container.nearbyScanner.mutableDevices.value = listOf(nearby("One"), nearby("Two")) }
        compose.waitForIdle()

        compose.onNodeWithText("➕ Play on… · 📡 2 nearby").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Two", substring = true).assertExists()
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val SETTLE_MS = 500L
        const val MIN_SWATCH_DP = 48
        const val MAX_ROW_DP = 80
    }
}
