package com.dewijones92.totum.uploads

import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.innertube.actions.fake.FakeYouTubeActions
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import com.dewijones92.totum.innertube.subscriptions.SubscribedChannel
import com.dewijones92.totum.innertube.subscriptions.SubscriptionsResult
import com.dewijones92.totum.innertube.subscriptions.fake.FakeYouTubeSubscriptions
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.video.AccountSubscriptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InboxSourcesTest {

    private val channelId = "UCaaaaaaaaaaaaaaaaaaaaaa"
    private val channel = SubscribedChannel(
        channelId = channelId,
        title = "Some Channel",
        channelUrl = requireNotNull(SubscribedChannel.channelUrlFor(channelId)),
        avatarUrl = null,
    )

    private fun TestScope.accountWith(complete: Boolean) = AccountSubscriptions(
        FakeYouTubeSubscriptions(SubscriptionsResult.Success(listOf(channel), complete = complete)),
        FakeYouTubeActions(),
        YouTubeAccount(
            FakeYouTubeAuth(),
            InMemoryTokenStore(OAuthTokens(AccessToken("at"), RefreshToken("rt"), expiresAtEpochSeconds = 3_600)),
            nowEpochSeconds = { 0 },
        ),
        CoroutineScope(StandardTestDispatcher(testScheduler)),
    )

    private suspend fun TestScope.inbox(settings: AppPreferences.Settings, complete: Boolean): InboxSources {
        val account = accountWith(complete)
        account.refresh(force = true)
        advanceUntilIdle()
        return inboxSourcesOf(settings, FakePodcastRepository(), account)
    }

    @Test
    fun `a half-read subscription list is not taken for the whole list`() = runTest {
        val all = inbox(AppPreferences.Settings(inboxAll = true), complete = false)
        val chosen = inbox(AppPreferences.Settings(inboxSources = setOf("yt:$channelId")), complete = false)

        assertEquals(listOf("Some Channel"), all.sources.map { it.title })
        assertFalse("what the inbox remembers of the missing channels must be kept", all.complete)
        assertFalse(chosen.complete)
    }

    @Test
    fun `a list read to its end is the whole list`() = runTest {
        assertTrue(inbox(AppPreferences.Settings(inboxAll = true), complete = true).complete)
    }
}
