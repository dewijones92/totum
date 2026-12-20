package com.dewijones92.totum.subscriptions

import com.dewijones92.totum.ShareArrival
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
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

    /** Answers the first fetch at once; every later fetch waits on the gate, then answers anew. */
    private class SequencedYouTubeSubscriptions(
        private val first: List<SubscribedChannel>,
        private val gate: CompletableDeferred<Unit>,
        private val later: List<SubscribedChannel>,
    ) : YouTubeSubscriptions {
        private var calls = 0

        override suspend fun list(): SubscriptionsResult {
            calls++
            if (calls > 1) gate.await()
            return SubscriptionsResult.Success(if (calls == 1) first else later)
        }
    }

    @Test
    fun `a re-export waits for the refresh it started, not the list already there`() = runTest {
        var nowMs = CLOCK_START_MS
        val gate = CompletableDeferred<Unit>()
        val account = accountSubscriptions(
            signedIn = true,
            subscriptions = SequencedYouTubeSubscriptions(listOf(CHANNEL), gate, listOf(OTHER_CHANNEL)),
            now = { nowMs },
        )
        account.refresh()
        advanceUntilIdle()
        assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

        // Past the freshness window, so the export's refresh really does refetch — and the
        // list it already holds must not be handed over while that refetch is still running.
        nowMs += PAST_FRESHNESS_MS
        val pending = async { SubscriptionsExport.awaitChannels(account) }
        runCurrent()
        assertTrue("the export must wait for the refresh it started", pending.isActive)

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(OTHER_CHANNEL.title), pending.await().map { it.title })
    }

    @Test
    fun `a fresh export request is offered once and consumed once`() {
        var offers = 0
        var consumed = 0

        val handled = SubscriptionsExport.handle(
            isExportRequest = true,
            via = "test",
            arrival = { ShareArrival.FRESH },
            offer = { offers++ },
            onConsumed = { consumed++ },
        )

        assertTrue(handled)
        assertEquals(1, offers)
        assertEquals(1, consumed)
    }

    @Test
    fun `a replayed export request is taken but never offered`() {
        for (verdict in listOf(ShareArrival.REOPENED_FROM_RECENTS, ShareArrival.RESTORED)) {
            var offers = 0
            var consumed = 0

            val handled = SubscriptionsExport.handle(
                isExportRequest = true,
                via = "test",
                arrival = { verdict },
                offer = { offers++ },
                onConsumed = { consumed++ },
            )

            assertTrue("$verdict is still an export request, so the router takes it", handled)
            assertEquals("$verdict must not offer the export again", 0, offers)
            assertEquals("$verdict must not consume again", 0, consumed)
        }
    }

    @Test
    fun `an unrelated intent is not an export request`() {
        var arrivals = 0

        val handled = SubscriptionsExport.handle(
            isExportRequest = false,
            via = "test",
            arrival = {
                arrivals++
                ShareArrival.FRESH
            },
            offer = { fail("an unrelated intent must not offer an export") },
            onConsumed = { fail("an unrelated intent must not consume anything") },
        )

        assertFalse(handled)
        assertEquals("the arrival verdict is only asked of export requests", 0, arrivals)
    }

    private fun TestScope.accountSubscriptions(
        signedIn: Boolean,
        subscriptions: YouTubeSubscriptions,
        now: () -> Long = System::currentTimeMillis,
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
            now,
        )
    }

    private companion object {
        /** The fake clock's starting reading: arbitrary, but well past AccountSubscriptions' "never loaded" 0. */
        const val CLOCK_START_MS = 1_000_000L

        /** Just beyond the 60s freshness window, so the export's refresh really does refetch. */
        const val PAST_FRESHNESS_MS = 61_000L

        val TOKENS = OAuthTokens(AccessToken("at"), RefreshToken("rt"), expiresAtEpochSeconds = 3_600)

        val CHANNEL = SubscribedChannel(
            channelId = "UCaaaaaaaaaaaaaaaaaaaaaa",
            title = "Some Channel",
            channelUrl = requireNotNull(SubscribedChannel.channelUrlFor("UCaaaaaaaaaaaaaaaaaaaaaa")),
            avatarUrl = null,
        )

        val OTHER_CHANNEL = SubscribedChannel(
            channelId = "UCbbbbbbbbbbbbbbbbbbbbbb",
            title = "Another Channel",
            channelUrl = requireNotNull(SubscribedChannel.channelUrlFor("UCbbbbbbbbbbbbbbbbbbbbbb")),
            avatarUrl = null,
        )
    }
}
