package com.dewijones92.totum.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.content.ContentRefresher
import com.dewijones92.totum.data.content.SeenItemsTracker
import com.dewijones92.totum.data.content.SourceUpdate
import com.dewijones92.totum.data.content.SubscriptionItemsSource
import com.dewijones92.totum.data.content.fake.InMemorySeenItemsTracker
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.diagnostics.SEND_STATE_KEY
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.theme.TotumTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SettingsWorkOutlivesThePageTest {

    @get:Rule
    val compose = createComposeRule()

    private val resources get() = InstrumentationRegistry.getInstrumentation().targetContext.resources

    @Test
    fun aContentCheckGoesOnAfterThePageIsLeftAndCannotBeStartedTwice() {
        val gate = CompletableDeferred<Unit>()
        var started = 0
        var finished = 0
        val source = SubscriptionItemsSource {
            started++
            gate.await()
            finished++
            emptyList()
        }
        val refresher = ContentRefresher(listOf(source), InMemorySeenItemsTracker())
        val container = FakeAppContainer(contentRefresher = refresher)
        var onPage by mutableStateOf(true)
        compose.setContent { TotumTheme { if (onPage) CheckForContentRow(container) } }

        compose.onNodeWithText(resources.getString(R.string.settings_check_content)).performClick()
        compose.waitUntil(WAIT_MS) { started == 1 }
        onPage = false
        compose.waitForIdle()
        assertTrue(container.operations.isRunning(CHECK_CONTENT_KEY))

        onPage = true
        compose.onNodeWithText(resources.getString(R.string.settings_check_content_running)).assertIsNotEnabled()

        gate.complete(Unit)
        compose.waitUntil(WAIT_MS) { finished == 1 && !container.operations.isRunning(CHECK_CONTENT_KEY) }
        compose.onNodeWithText(resources.getString(R.string.settings_check_content)).assertIsEnabled()
        assertEquals(1, started)
    }

    @Test
    fun aContentCheckThatFailsAfterThePageIsLeftIsStillTold() {
        val gate = CompletableDeferred<Unit>()
        val feed = MediaSource.PodcastFeed(SourceId("a"), "a", HttpUrl.of("https://example.com/a.xml"))
        val source = SubscriptionItemsSource {
            gate.await()
            listOf(SourceUpdate(feed, emptyList()))
        }
        val full = object : SeenItemsTracker {
            override fun newItems(source: SourceId, items: List<MediaItem>): List<MediaItem> = error("no room left")
            override fun markSeen(source: SourceId, items: List<MediaItem>) = Unit
        }
        val container = FakeAppContainer(contentRefresher = ContentRefresher(listOf(source), full))
        val told = mutableListOf<String>()
        var onPage by mutableStateOf(true)
        compose.setContent { TotumTheme { if (onPage) CheckForContentRow(container, tell = { told += it.words }) } }

        compose.onNodeWithText(resources.getString(R.string.settings_check_content)).performClick()
        compose.waitUntil(WAIT_MS) { container.operations.isRunning(CHECK_CONTENT_KEY) }
        onPage = false
        compose.waitForIdle()
        gate.complete(Unit)

        compose.waitUntil(WAIT_MS) { told.isNotEmpty() }
        assertEquals(listOf(resources.getString(R.string.settings_check_content_failed, "no room left")), told)
    }

    @Test
    fun theSendMyStateRowIsBusyOnlyWhileAStateIsBeingSent() {
        val container = FakeAppContainer()
        val gate = CompletableDeferred<Unit>()
        compose.setContent { TotumTheme { SendStateRow(container) } }
        container.applicationScope.launch {
            container.operations.tracking(SEND_STATE_KEY, OperationKind.TASK, "state") {
                gate.await()
                OperationEnd.Done(1)
            }
        }
        compose.waitUntil(WAIT_MS) { container.operations.isRunning(SEND_STATE_KEY) }
        compose.onNodeWithText(resources.getString(R.string.settings_send_state_sending)).assertIsNotEnabled()

        gate.complete(Unit)

        compose.waitUntil(WAIT_MS) { !container.operations.isRunning(SEND_STATE_KEY) }
        compose.onNodeWithText(resources.getString(R.string.settings_send_state)).assertIsEnabled()
        assertFalse(container.operations.isRunning(SEND_STATE_KEY))
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
