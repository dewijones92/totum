package com.dewijones92.totum.ui

import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetControl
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
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.POLITE_BANNER_TAG
import com.dewijones92.totum.ui.library.DOWNLOAD_GROUP_TAG
import com.dewijones92.totum.ui.library.DOWNLOAD_GROUP_TOGGLE_TAG
import com.dewijones92.totum.ui.queue.PLAY_ON_ROW_TAG
import com.dewijones92.totum.ui.queue.QUEUE_LIST_TAG
import com.dewijones92.totum.ui.queue.queueGroupHeaderTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class TheShellStaysClearOfTheStatusBarTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class Pi : TargetsApi {
        private val targets = listOf(
            TargetState(Target("tv", "The TV", TargetKind.TV)),
            TargetState(Target("speaker", "The speaker", TargetKind.SPEAKER)),
        )

        override suspend fun targets() = HomeAnswer.Ok(TargetsAnswer(targets))
        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
    }

    @Before
    fun drawBehindTheBarsAsTheAppDoes() {
        compose.runOnUiThread { compose.activity.enableEdgeToEdge() }
    }

    private fun show(container: FakeAppContainer) {
        compose.setContent { TotumTheme { AppShell(container) } }
        compose.waitForIdle()
    }

    private fun showTheQueueWithDevices(): FakeAppContainer {
        val container = FakeAppContainer(targetsApi = Pi())
        show(container)
        compose.waitUntil(WAIT_MS) { container.targets.options.value.size > 1 }
        tab(R.string.destination_queue)
        compose.waitUntil(WAIT_MS) { deviceRow().fetchSemanticsNodes().isNotEmpty() }
        return container
    }

    private fun tab(label: Int) {
        compose.onNode(hasText(compose.activity.getString(label)) and hasClickAction()).performClick()
        compose.waitForIdle()
    }

    private fun deviceRow() = compose.onAllNodes(hasText(compose.activity.getString(R.string.target_chip_phone)))

    private fun deviceRowTop() = deviceRow().fetchSemanticsNodes().first().boundsInWindow.top

    private fun playOnRows() = compose.onAllNodesWithTag(PLAY_ON_ROW_TAG).fetchSemanticsNodes().size

    private fun statusBar(): Float {
        val height = compose.runOnUiThread {
            ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
                ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
        }
        assertTrue("the app draws behind a status bar, or this test proves nothing: $height px", height > 0)
        return height.toFloat()
    }

    private fun assertTheFirstThingDrawnIsClearOf(statusBar: Float) {
        val first = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) or hasClickAction())
            .fetchSemanticsNodes()
            .filter { it.boundsInWindow.height > 0f }
            .minBy { it.boundsInWindow.top }
        val name = first.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
            ?: first.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        assertTrue(
            "\"$name\" starts at ${first.boundsInWindow.top} px, under a status bar of $statusBar px",
            first.boundsInWindow.top >= statusBar,
        )
    }

    @Test
    fun theQueueTabStartsBelowTheStatusBarWithNoBannerUp() {
        showTheQueueWithDevices()
        TestShots.take("queue-tab-below-the-status-bar")

        assertEquals("the Queue has its own device row and not the shell's", 0, playOnRows())
        assertTheFirstThingDrawnIsClearOf(statusBar())
    }

    @Test
    fun aTabWithNoDeviceToPlayOnStartsBelowTheStatusBar() {
        show(FakeAppContainer())

        listOf(R.string.destination_videos, R.string.destination_library).forEach { label ->
            tab(label)
            assertEquals("no home server and nothing nearby, so no device row", 0, playOnRows())
            assertTheFirstThingDrawnIsClearOf(statusBar())
        }
    }

    @Test
    fun aBannerThatComesAndGoesOnTheQueueTabPadsTheStatusBarOnceAndLeavesTheTabClearOfIt() {
        val container = showTheQueueWithDevices()
        val statusBar = statusBar()
        val before = deviceRowTop()
        assertTrue("the device row starts at $before px, under a status bar of $statusBar px", before >= statusBar)

        compose.mainClock.autoAdvance = false
        container.polite.gate.tooManyRequests("the test", SLOW_DOWN_MS)
        compose.mainClock.advanceTimeBy(BANNER_IS_UP_MS)
        val banner = compose.onNodeWithTag(POLITE_BANNER_TAG).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
        val title = compose.onNodeWithText(compose.activity.getString(R.string.polite_slow_down_title))
            .fetchSemanticsNode().boundsInWindow
        assertEquals("the banner's colour reaches the top of the screen", 0f, banner.top, ROUNDING_PX)
        assertTrue(
            "the banner's words start at ${title.top} px: below the status bar of $statusBar px, and only one of it",
            title.top >= statusBar && title.top < 2 * statusBar,
        )
        assertEquals(
            "the device row follows the banner as closely as it follows the status bar",
            banner.bottom + (before - statusBar),
            deviceRowTop(),
            ROUNDING_PX,
        )

        repeat(LOOKS_WHILE_IT_GOES) { look ->
            compose.mainClock.advanceTimeBy(BETWEEN_LOOKS_MS)
            val top = deviceRowTop()
            assertTrue("look $look: the device row is at $top px, under the status bar", top >= statusBar - ROUNDING_PX)
        }
        compose.onNodeWithTag(POLITE_BANNER_TAG).assertDoesNotExist()
        assertEquals("the device row is back where it was", before, deviceRowTop(), ROUNDING_PX)
    }

    private fun playable(id: String, title: String, author: String? = null) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("torrent"),
            title = title,
            publishedAt = null,
            duration = null,
            author = author,
            mediaUrl = HttpUrl.of("https://example.com/file.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun assertStaysBelowTheStatusBar(tag: String, list: SemanticsMatcher) {
        repeat(SWIPES) {
            compose.onNode(list).performTouchInput { swipeUp() }
            compose.waitForIdle()
        }
        val statusBar = statusBar()
        val heading = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().positionInWindow.y
        assertTrue("$tag is at $heading px, under a status bar of $statusBar px", heading >= statusBar - ROUNDING_PX)
        val room = compose.onNode(list).fetchSemanticsNode()
        assertTrue(
            "$tag is at $heading px, and stays at the top of its list, which begins at ${room.positionInWindow.y} px",
            heading < room.positionInWindow.y + room.size.height / 4,
        )
    }

    @Test
    fun deepInAnOpenGroupInDownloadsItsCardStaysBelowTheStatusBar() {
        val downloads = FakeDownloadManager()
        (1..ROWS).map { playable("torrent:aaa:$it", "Chapter $it", "The Whole Audiobook") }.forEach { file ->
            downloads.know(file)
            downloads.setDownloading(file.item.id, downloadedBytes = 25, totalBytes = 100)
        }
        show(FakeAppContainer(downloadManager = downloads))
        tab(R.string.destination_library)
        compose.onNodeWithText(compose.activity.getString(R.string.library_downloads)).performClick()
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(DOWNLOAD_GROUP_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(DOWNLOAD_GROUP_TOGGLE_TAG).performClick()
        compose.waitForIdle()

        val list = hasScrollToNodeAction() and hasAnyDescendant(hasTestTag(DOWNLOAD_GROUP_TAG))
        assertStaysBelowTheStatusBar(DOWNLOAD_GROUP_TAG, list)
        TestShots.take("downloads-open-group-in-the-shell")
    }

    @Test
    fun deepInAGroupInTheQueueItsHeadingStaysBelowTheStatusBar() {
        val container = FakeAppContainer()
        val group = QueueGroup("album:a", "Group a")
        container.playbackQueue.playAll((1..ROWS).map { playable("a$it", "Item $it") }, group)
        show(container)
        tab(R.string.destination_queue)
        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTag(QUEUE_LIST_TAG).fetchSemanticsNodes().isNotEmpty() }

        assertStaysBelowTheStatusBar(queueGroupHeaderTag(group.id), hasTestTag(QUEUE_LIST_TAG))
    }

    private companion object {
        const val ROWS = 100
        const val SWIPES = 5
        const val WAIT_MS = 10_000L
        const val SLOW_DOWN_MS = 10 * 60_000L
        const val BANNER_IS_UP_MS = 1_000L
        const val BETWEEN_LOOKS_MS = 100L
        const val LOOKS_WHILE_IT_GOES = 60
        const val ROUNDING_PX = 1f
    }
}
