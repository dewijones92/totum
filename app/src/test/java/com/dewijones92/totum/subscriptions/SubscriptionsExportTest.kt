package com.dewijones92.totum.subscriptions

import com.dewijones92.totum.innertube.actions.fake.FakeYouTubeActions
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import com.dewijones92.totum.innertube.subscriptions.SubscribedChannel
import com.dewijones92.totum.innertube.subscriptions.SubscriptionsResult
import com.dewijones92.totum.innertube.subscriptions.YouTubeSubscriptions
import com.dewijones92.totum.video.AccountSubscriptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SubscriptionsExportTest {

    /** A subscriptions fetch that only answers once the test opens the gate. */
    private class DelayedYouTubeSubscriptions(
        private val gate: CompletableDeferred<Unit>,
        private val channels: List<SubscribedChannel>,
    ) : YouTubeSubscriptions {
        override suspend fun list(): SubscriptionsResult {
            gate.await()
            return SubscriptionsResult.Success(channels)
        }
    }

    @Test
    fun `the export waits for the account channels to load`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val account = accountSubscriptions(
            signedIn = true,
            subscriptions = DelayedYouTubeSubscriptions(gate, listOf(CHANNEL)),
        )

        val pending = async { SubscriptionsExport.awaitChannels(account) }
        runCurrent()
        assertTrue("the export must not settle before the channel load lands", pending.isActive)

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(CHANNEL.title), pending.await().map { it.title })
    }

    @Test
    fun `signed out, the export goes ahead with no channels`() = runTest {
        val account = accountSubscriptions(
            signedIn = false,
            subscriptions = DelayedYouTubeSubscriptions(CompletableDeferred(), listOf(CHANNEL)),
        )

        val channels = SubscriptionsExport.awaitChannels(account)

        assertEquals(emptyList<String>(), channels.map { it.title })
    }

    private fun TestScope.accountSubscriptions(
        signedIn: Boolean,
        subscriptions: YouTubeSubscriptions,
    ): AccountSubscriptions {
        val account = YouTubeAccount(
            FakeYouTubeAuth(),
            InMemoryTokenStore(if (signedIn) TOKENS else null),
            nowEpochSeconds = { 0 },
        )
        return AccountSubscriptions(
            subscriptions,
            FakeYouTubeActions(),
            account,
            CoroutineScope(StandardTestDispatcher(testScheduler)),
        )
    }

    private companion object {
        val TOKENS = OAuthTokens(AccessToken("at"), RefreshToken("rt"), expiresAtEpochSeconds = 3_600)

        val CHANNEL = SubscribedChannel(
            channelId = "UCaaaaaaaaaaaaaaaaaaaaaa",
            title = "Some Channel",
            channelUrl = requireNotNull(SubscribedChannel.channelUrlFor("UCaaaaaaaaaaaaaaaaaaaaaa")),
            avatarUrl = null,
        )
    }
}
