package com.dewijones92.totum.ui.search

import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.queue.RefusedTap
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.MESSAGE_TAG
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** The real shell, search page and queue over a stand-in engine that finds a video and cannot play it. */
class AVideoInSearchThatWillNotPlaySaysSoTest {

    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    private lateinit var container: FakeAppContainer

    @Test
    fun itIsToldWhereEveryOtherListTellsIt() {
        val engine = FakeYtDlpEngine().apply {
            registerSearch("time", listOf(FakeYtDlpEngine.sampleSearchEntry(id = "gone", title = VIDEO)))
        }
        val told = CopyOnWriteArrayList<RefusedTap>()
        composeTestRule.runOnUiThread {
            container = FakeAppContainer(ytDlpEngine = engine)
            container.applicationScope.launch(start = CoroutineStart.UNDISPATCHED) {
                container.playbackQueue.refusedTaps.collect { told += it }
            }
            composeTestRule.activity.setContent { TotumTheme { AppShell(container, askForNotifications = {}) } }
        }
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread { SearchRequests.request("time", via = "test") }
        val row = hasText(VIDEO, substring = true)
        composeTestRule.waitUntil(APPEARS_MS) {
            composeTestRule.onAllNodes(row).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onAllNodes(row).onFirst().performClick()

        composeTestRule.waitUntil(APPEARS_MS) {
            composeTestRule.onAllNodes(row and hasAnyAncestor(hasTestTag(MESSAGE_TAG)))
                .fetchSemanticsNodes().isNotEmpty()
        }
        TestShots.take("search-video-will-not-play", withoutToasts = true)
        assertEquals(VIDEO, told.first().title)
        assertTrue("a failure, so nothing cuts it short", container.teller.showing.value?.message is Message.Failure)
    }

    @After
    fun tearDown() {
        SearchRequests.consumed()
        composeTestRule.runOnUiThread { if (::container.isInitialized) container.applicationScope.cancel() }
    }

    private companion object {
        const val VIDEO = "A film that is gone"
        const val APPEARS_MS = 15_000L
    }
}
