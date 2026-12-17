package com.dewijones92.totum.ui.queue

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.SeekSteps
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.scrollListToTopUntil
import com.dewijones92.totum.ui.player.DESTINATION_BADGE_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class TargetBarAcrossTabsTest {

    @get:Rule
    val compose = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private class Pi(var targets: List<TargetState>) : TargetsApi {
        val controls = CopyOnWriteArrayList<TargetControl>()
        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(targets))
        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            controls += control
            return HomeAnswer.No("unused")
        }
    }

    private fun item(id: String, title: String) = BackupItem(
        id,
        "feed",
        title,
        mediaUrl = "https://example.com/$id.mp3",
        contentKind = "STANDARD",
        playbackType = "AUDIO",
    )

    private val lg = TargetState(
        Target("lg-tv", "LG TV", TargetKind.TV),
        entries = listOf(TargetEntry(item("a", "Episode one")), TargetEntry(item("b", "Episode two"))),
        at = 0,
        playing = true,
        linked = true,
        positionMs = 125_000,
        durationMs = 600_000,
    )
    private val soundbar = TargetState(Target("bar", "Soundbar", TargetKind.SPEAKER))

    private fun onThePhone() = PlayableItem(
        item = MediaItem(
            id = MediaItemId("phone-item"),
            sourceId = SourceId("s"),
            title = "On the phone",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.test/phone.mp3"),
        ),
        handle = PlayHandle.Podcast(),
    )

    private fun start(pi: Pi, select: String? = "lg-tv", phonePlays: Boolean = true): FakeAppContainer {
        val container = FakeAppContainer(targetsApi = pi)
        if (phonePlays) container.playbackQueue.playAll(listOf(onThePhone()))
        compose.setContent { TotumTheme { AppShell(container) } }
        compose.waitUntil(WAIT_MS) { container.targets.options.value.size > 1 }
        if (select != null) {
            container.targets.select(select)
            compose.waitUntil(WAIT_MS) { container.targets.selected.value == select }
        }
        compose.waitForIdle()
        return container
    }

    private fun tab(label: Int) =
        compose.onNode(hasText(context.getString(label)) and hasClickAction()).performClick()

    private fun badges() = compose.onAllNodesWithTag(DESTINATION_BADGE_TAG, useUnmergedTree = true)

    private fun badgeCount() = badges().fetchSemanticsNodes().size

    private fun miniPlayerCount() =
        compose.onAllNodesWithContentDescription(context.getString(R.string.skip_to_next)).fetchSemanticsNodes().size

    private fun describedCount(res: Int) =
        compose.onAllNodesWithContentDescription(context.getString(res)).fetchSemanticsNodes().size

    @Test
    fun aChosenDeviceThatIsPlayingIsTheOnePlayerOnEveryTab() {
        val container = start(Pi(listOf(lg, soundbar)), select = null)
        assertEquals("before a device is chosen the phone's own player is there", 0, badgeCount())
        assertEquals(1, miniPlayerCount())

        container.targets.select("lg-tv")
        compose.waitForIdle()
        listOf(R.string.destination_videos, R.string.destination_library, R.string.destination_queue).forEach { tab ->
            tab(tab)
            compose.waitForIdle()
            assertEquals("the device's player says where it plays on the tab $tab", 1, badgeCount())
            assertEquals("there is exactly one mini player on the tab $tab", 1, miniPlayerCount())
        }

        container.targets.select(null)
        compose.waitForIdle()
        assertEquals(0, badgeCount())
        assertEquals(1, miniPlayerCount())
    }

    @Test
    fun theMiniPlayerNamesTheDeviceItPlaysOnInItsOwnColour() {
        val container = start(Pi(listOf(lg, soundbar)))
        tab(R.string.destination_videos)
        compose.waitForIdle()

        TestShots.take("one-player-mini-videos-tab")
        compose.onNodeWithText("📺 LG TV").assertIsDisplayed()
        compose.onNodeWithText("Episode one").assertIsDisplayed()
        val colour = TargetColours.of(container.targets.colours.value, "lg-tv")
        assertTrue("the device has a colour of its own, not the phone's", colour != TargetColours.PHONE)
    }

    @Test
    fun theMiniPlayersButtonsDriveTheDeviceAndTheFullPlayersSeekByTheSharedSteps() {
        val pi = Pi(listOf(lg, soundbar))
        start(pi)
        tab(R.string.destination_videos)
        compose.waitForIdle()

        compose.onNodeWithContentDescription(context.getString(R.string.pause)).performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.skip_to_next)).performClick()
        badges().onFirst().performClick()
        compose.waitUntil(WAIT_MS) { describedCount(R.string.seek_back) > 0 }
        compose.onNodeWithContentDescription(context.getString(R.string.seek_back)).performScrollTo().performClick()
        compose.onNodeWithContentDescription(context.getString(R.string.seek_forward)).performScrollTo().performClick()
        compose.waitUntil(WAIT_MS) { pi.controls.size == 4 }

        assertEquals(
            listOf(TargetAction.PAUSE, TargetAction.NEXT, TargetAction.SEEK, TargetAction.SEEK),
            pi.controls.map { it.action },
        )
        assertEquals(125_000 - SeekSteps.BACK_MS, pi.controls[2].positionMs)
        assertEquals(125_000 + SeekSteps.FORWARD_MS, pi.controls[3].positionMs)
        TestShots.take("one-player-full-on-target")
    }

    @Test
    fun tappingTheMiniPlayerOpensTheFullPlayerStillPlayingOnThatDevice() {
        val container = start(Pi(listOf(lg, soundbar)))
        tab(R.string.destination_videos)
        compose.waitForIdle()
        assertEquals(0, describedCount(R.string.seek_back))

        badges().onFirst().performClick()
        compose.waitUntil(WAIT_MS) { describedCount(R.string.seek_back) > 0 }

        assertEquals("lg-tv", container.targets.selected.value)
    }

    @Test
    fun aChosenDeviceWithNothingToShowLeavesThePhonesPlayerWhereItIs() {
        start(Pi(listOf(lg.copy(entries = emptyList(), at = -1, playing = false), soundbar)))

        assertEquals(0, badgeCount())
        assertEquals(1, miniPlayerCount())
    }

    @Test
    fun theQueueTabHasTheOnePlayerAndASlimStatusPageWithNoSecondSetOfControls() {
        val pi = Pi(listOf(lg.copy(playing = false), soundbar))
        start(pi)
        tab(R.string.destination_queue)
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(REMOTE_LIST_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.scrollListToTopUntil(hasTestTag(REMOTE_HEADING_TAG), hasTestTag(REMOTE_LIST_TAG), WAIT_MS)

        assertEquals("the one player is drawn on the Queue tab too", 1, badgeCount())
        assertEquals("only the one player offers Play", 1, describedCount(R.string.play))
        assertEquals("the page has no seek buttons of its own", 0, describedCount(R.string.seek_back))
        assertEquals(0, describedCount(R.string.seek_forward))
        TestShots.take("one-player-queue-tab")
    }

    @Test
    fun aDevicesChipSaysItsStateAndNotWhatItPlays() {
        start(Pi(listOf(lg, soundbar)))
        tab(R.string.destination_queue)
        compose.waitUntil(WAIT_MS) { doingNodes().fetchSemanticsNodes().isNotEmpty() }

        doingNodes().onFirst().assertTextEquals("▶️ Playing")
        TestShots.take("target-chips-doing")
    }

    @Test
    fun aPlayingDevicesChipIsNoTallerThanAnIdleOnesHoweverLongItsTitle() {
        val title = "A very long episode title that would wrap over several lines inside a narrow device chip"
        val long = lg.copy(entries = listOf(TargetEntry(item("a", title)), TargetEntry(item("b", "Episode two"))))
        start(Pi(listOf(long, soundbar)))
        tab(R.string.destination_queue)
        compose.waitUntil(WAIT_MS) { doingNodes().fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        TestShots.take("target-chips-long-title")

        val heights = compose.onAllNodesWithTag(CHIP_TAG).fetchSemanticsNodes().map { it.size.height }
        assertTrue("the phone's chip, the device's chip and ➕ More are all drawn: $heights", heights.size >= 3)
        assertTrue(
            "every chip in the row is the same height, give or take a pixel of rounding: $heights",
            heights.max() - heights.min() <= ROUNDING_PX
        )
        doingNodes().onFirst().assertTextEquals("▶️ Playing")
    }

    @Test
    fun theTitleStaysInThePlayOnMenuWhileTheRowsChipSaysOnlyTheState() {
        start(Pi(listOf(lg, soundbar)))
        tab(R.string.destination_videos)
        compose.waitUntil(WAIT_MS) { doingNodes().fetchSemanticsNodes().isNotEmpty() }

        doingNodes().onFirst().assertTextEquals("▶️ Playing")
        compose.onNodeWithTag(CHIP_TAG).performClick()
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithTag(PLAY_ON_DOING_PREFIX + "lg-tv", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag(PLAY_ON_DOING_PREFIX + "lg-tv", useUnmergedTree = true)
            .assertTextEquals("▶️ Episode one")
    }

    private fun doingNodes() = compose.onAllNodesWithTag(CHIP_DOING_TAG, useUnmergedTree = true)

    @Test
    fun aPausedDeviceSaysPausedAndThePlayOnRowAgreesOnTheOtherTabs() {
        start(Pi(listOf(lg.copy(playing = false), soundbar)), select = null)
        tab(R.string.destination_videos)
        compose.waitForIdle()

        compose.onNodeWithTag(PLAY_ON_ROW_TAG).assertIsDisplayed()
        tab(R.string.destination_queue)
        compose.waitUntil(WAIT_MS) { doingNodes().fetchSemanticsNodes().isNotEmpty() }
        doingNodes().onFirst().assertTextEquals("⏸️ Paused")
    }

    private companion object {
        const val WAIT_MS = 10_000L
        const val ROUNDING_PX = 2
    }
}
