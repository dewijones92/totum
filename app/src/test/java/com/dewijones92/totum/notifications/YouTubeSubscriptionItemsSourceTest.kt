package com.dewijones92.totum.notifications

import com.dewijones92.totum.data.content.ContentRefresher
import com.dewijones92.totum.data.content.fake.InMemorySeenItemsTracker
import com.dewijones92.totum.innertube.feeds.FeedResult
import com.dewijones92.totum.innertube.feeds.fake.FakeYouTubeFeeds
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class YouTubeSubscriptionItemsSourceTest {

    private val feeds = FakeYouTubeFeeds()
    private val source = YouTubeSubscriptionItemsSource(feeds)

    @Test
    fun `a feed that could not be read throws, with the reason`() {
        feeds.default = FeedResult.Failure("HTTP 503")

        val thrown = assertThrows(IOException::class.java) { runTest { source.currentItems() } }

        assertTrue(thrown.toString(), "HTTP 503" in thrown.message.orEmpty())
    }

    @Test
    fun `signed out is nothing to check, not a failure`() = runTest {
        feeds.default = FeedResult.SignedOut

        assertTrue(source.currentItems().isEmpty())
    }

    @Test
    fun `a failed subscriptions check is not reported as nothing new`() = runTest {
        feeds.default = FeedResult.Failure("HTTP 503")
        val check = NewContentCheck(ContentRefresher(listOf(source), InMemorySeenItemsTracker()), { it }) { true }

        assertEquals(NewContentCheck.Outcome.NothingNew(failedSources = 1), check.run())
    }
}
