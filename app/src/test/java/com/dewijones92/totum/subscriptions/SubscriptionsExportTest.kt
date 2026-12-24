package com.dewijones92.totum.subscriptions

import com.dewijones92.totum.ShareArrival
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.actions.ActionResult
import com.dewijones92.totum.innertube.actions.VideoRating
import com.dewijones92.totum.innertube.actions.YouTubeActions
import com.dewijones92.totum.innertube.actions.fake.FakeYouTubeActions
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.TokenStore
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

    /**
     * The mirror image of [SequencedYouTubeSubscriptions]: the FIRST fetch waits on
     * the gate and answers with the list of the account that asked for it; every later
     * fetch answers at once with a different list — the one belonging to the account
     * that has since taken over the slot.
     */
    private class AccountSwitchSubscriptions(
        private val gate: CompletableDeferred<Unit>,
        private val first: List<SubscribedChannel>,
        private val later: List<SubscribedChannel>,
    ) : YouTubeSubscriptions {
        private var calls = 0

        override suspend fun list(): SubscriptionsResult {
            calls++
            if (calls == 1) gate.await()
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

    /** A subscriptions fetch that fails, the way a network or a revoked grant does. */
    private class FailingYouTubeSubscriptions(private val detail: String) : YouTubeSubscriptions {
        override suspend fun list(): SubscriptionsResult = SubscriptionsResult.Failure(detail)
    }

    /**
     * A fetch that read some pages and then failed: it kept the pages that worked and
     * says so. The list serves the UI, but it is not the account's whole subscriptions.
     */
    private class PartialYouTubeSubscriptions(
        private val channels: List<SubscribedChannel>,
    ) : YouTubeSubscriptions {
        override suspend fun list(): SubscriptionsResult =
            SubscriptionsResult.Success(channels, complete = false)
    }

    @Test
    fun `a partial channel load fails the export instead of exporting a short list as the whole`() = runTest {
        val account = accountSubscriptions(
            signedIn = true,
            subscriptions = PartialYouTubeSubscriptions(listOf(CHANNEL)),
        )

        try {
            SubscriptionsExport.awaitChannels(account)
            fail("a partial load must fail the export, not be handed over as the whole list")
        } catch (expected: SubscriptionsExport.ExportException) {
            assertTrue(expected.message.orEmpty().contains("partly"))
        }
    }

    @Test
    fun `an export over a list already there fails while that list is only partial`() = runTest {
        val account = accountSubscriptions(
            signedIn = true,
            subscriptions = PartialYouTubeSubscriptions(listOf(CHANNEL)),
        )
        account.refresh()
        advanceUntilIdle()
        assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

        try {
            SubscriptionsExport.awaitChannels(account)
            fail("a cached partial list must fail the export, not be handed over as the whole list")
        } catch (expected: SubscriptionsExport.ExportException) {
            assertTrue(expected.message.orEmpty().contains("partly"))
        }
    }

    @Test
    fun `emptying a partial list by unsubscribing from it does not make it the whole list`() = runTest {
        val account = accountSubscriptions(
            signedIn = true,
            subscriptions = PartialYouTubeSubscriptions(listOf(CHANNEL)),
        )
        account.refresh()
        advanceUntilIdle()
        assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

        account.setSubscribed(CHANNEL.asSource(), subscribed = false)
        assertEquals(emptyList<String>(), account.channels.value.map { it.title })

        try {
            SubscriptionsExport.awaitChannels(account)
            fail("a list emptied out of a partial load must fail the export, not export as the whole list")
        } catch (expected: SubscriptionsExport.ExportException) {
            assertTrue(expected.message.orEmpty().contains("partly"))
        }
    }

    @Test
    fun `a failed channel load fails the export instead of exporting without the channels`() = runTest {
        val account = accountSubscriptions(
            signedIn = true,
            subscriptions = FailingYouTubeSubscriptions("boom"),
        )

        try {
            SubscriptionsExport.awaitChannels(account)
            fail("a failed load must fail the export, not complete it around a missing list")
        } catch (expected: SubscriptionsExport.ExportException) {
            assertTrue(expected.message.orEmpty().contains("boom"))
        }
    }

    @Test
    fun `a channel load that never lands fails the export when the wait runs out`() = runTest {
        val account = accountSubscriptions(
            signedIn = true,
            subscriptions = DelayedYouTubeSubscriptions(CompletableDeferred(), listOf(CHANNEL)),
        )

        val pending = async { runCatching { SubscriptionsExport.awaitChannels(account, waitMs = 100) } }
        advanceUntilIdle()

        val failure = pending.await().exceptionOrNull()
        assertTrue("expected an ExportException, got $failure", failure is SubscriptionsExport.ExportException)
    }

    @Test
    fun `an account switch during the load keeps the old account's channels out of the export`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val store = InMemoryTokenStore(TOKENS)
        val account = YouTubeAccount(FakeYouTubeAuth(), store, nowEpochSeconds = { 0 })
        val subscriptions = AccountSubscriptions(
            AccountSwitchSubscriptions(gate, listOf(CHANNEL), listOf(OTHER_CHANNEL)),
            FakeYouTubeActions(),
            account,
            CoroutineScope(StandardTestDispatcher(testScheduler)),
            { CLOCK_START_MS },
        )

        val pending = async { runCatching { SubscriptionsExport.awaitChannels(subscriptions) } }
        runCurrent()
        store.save(TOKENS.copy(refreshToken = RefreshToken("someone-else")))
        gate.complete(Unit)
        advanceUntilIdle()

        val failure = pending.await().exceptionOrNull()
        assertTrue("expected an ExportException, got $failure", failure is SubscriptionsExport.ExportException)
        assertEquals(
            "the old account's channels were not published for the new one — " +
                "the list that stands is the new account's own",
            listOf(OTHER_CHANNEL.title),
            subscriptions.channels.value.map { it.title },
        )
    }

    @Test
    fun `the export waits for an unconfirmed subscription write and hands over its outcome`() = runTest {
        val openGate = CompletableDeferred<Unit>().apply { complete(Unit) }
        val writeGate = CompletableDeferred<ActionResult>()
        val account = accountSubscriptions(
            signedIn = true,
            subscriptions = DelayedYouTubeSubscriptions(openGate, listOf(CHANNEL)),
            actions = GatedYouTubeActions(writeGate),
        )
        account.refresh()
        advanceUntilIdle()
        assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

        val write = async { account.setSubscribed(OTHER_CHANNEL.asSource(), subscribed = true) }
        runCurrent()

        val pending = async { runCatching { SubscriptionsExport.awaitChannels(account) } }
        runCurrent()
        assertTrue(
            "the export must not settle while a subscription write is unanswered",
            pending.isActive,
        )

        writeGate.complete(ActionResult.Success)
        assertTrue(write.await())
        val exported = pending.await().getOrThrow()
        assertEquals(
            listOf(CHANNEL.title, OTHER_CHANNEL.title),
            exported.map { it.title },
        )
    }

    @Test
    fun `a subscription write that is never answered fails the export when the wait runs out`() = runTest {
        val openGate = CompletableDeferred<Unit>().apply { complete(Unit) }
        val writeGate = CompletableDeferred<ActionResult>()
        val account = accountSubscriptions(
            signedIn = true,
            subscriptions = DelayedYouTubeSubscriptions(openGate, listOf(CHANNEL)),
            actions = GatedYouTubeActions(writeGate),
        )
        account.refresh()
        advanceUntilIdle()

        val write = async { account.setSubscribed(OTHER_CHANNEL.asSource(), subscribed = true) }
        runCurrent()

        val pending = async { runCatching { SubscriptionsExport.awaitChannels(account, waitMs = 100) } }
        advanceUntilIdle()

        val failure = pending.await().exceptionOrNull()
        assertTrue("expected an ExportException, got $failure", failure is SubscriptionsExport.ExportException)
        assertTrue(
            "the refusal names the unconfirmed change, got: ${failure?.message}",
            failure?.message.orEmpty().contains("still being confirmed"),
        )

        writeGate.complete(ActionResult.Failure("test over"))
        assertFalse(write.await())
    }

    /** A token store whose next load can be held open by the test. */
    private class GatedTokenStore(initial: OAuthTokens?) : TokenStore {
        private var tokens = initial
        private var gate: CompletableDeferred<Unit>? = null

        /** Holds the NEXT load open until the returned gate is completed. */
        fun holdNextLoad(): CompletableDeferred<Unit> {
            val next = CompletableDeferred<Unit>()
            gate = next
            return next
        }

        override suspend fun load(): OAuthTokens? {
            val held = gate
            if (held != null) {
                gate = null
                held.await()
            }
            return tokens
        }

        override suspend fun save(tokens: OAuthTokens) {
            this.tokens = tokens
        }

        override suspend fun clear() {
            tokens = null
        }
    }

    /**
     * The export's settled-writes wait runs BEFORE its session read, and the
     * session read suspends — token storage switches dispatchers — so a write
     * can begin while the read is parked, after the wait has already passed.
     * The snapshot must ask the wait's question again: a list carrying a
     * change YouTube has not answered is not handed over.
     */
    @Test
    fun `a write that begins while the export is reading the session still fails the export`() = runTest {
        val openGate = CompletableDeferred<Unit>().apply { complete(Unit) }
        val writeGate = CompletableDeferred<ActionResult>()
        val store = GatedTokenStore(TOKENS)
        val account = YouTubeAccount(FakeYouTubeAuth(), store, nowEpochSeconds = { 0 })
        val subscriptions = AccountSubscriptions(
            DelayedYouTubeSubscriptions(openGate, listOf(CHANNEL)),
            GatedYouTubeActions(writeGate),
            account,
            CoroutineScope(StandardTestDispatcher(testScheduler)),
            { CLOCK_START_MS },
        )
        subscriptions.refresh()
        advanceUntilIdle()
        assertEquals(listOf(CHANNEL.title), subscriptions.channels.value.map { it.title })

        val stampGate = store.holdNextLoad()
        val pending = async { runCatching { SubscriptionsExport.awaitChannels(subscriptions) } }
        advanceUntilIdle()

        val write = async { subscriptions.setSubscribed(OTHER_CHANNEL.asSource(), subscribed = true) }
        advanceUntilIdle()
        assertEquals(1, subscriptions.writesInFlight.value)

        stampGate.complete(Unit)
        advanceUntilIdle()

        val failure = pending.await().exceptionOrNull()
        assertTrue("expected an ExportException, got $failure", failure is SubscriptionsExport.ExportException)
        assertTrue(
            "the refusal names the unconfirmed change, got: ${failure?.message}",
            failure?.message.orEmpty().contains("still being confirmed"),
        )

        writeGate.complete(ActionResult.Success)
        assertTrue(write.await())
    }

    /**
     * A channel reached by its handle has no `/channel/<id>` to write to, so
     * subscribing to it is a local-only edit: the list then holds a membership
     * YouTube has never seen and will never confirm, and it is no longer known
     * to be the account's whole list — the export must refuse it, rather than
     * serialise the entry as a YouTube subscription it cannot name.
     */
    @Test
    fun `a channel the account cannot mirror makes the list unexportable until a load makes it whole`() =
        runTest {
            val openGate = CompletableDeferred<Unit>().apply { complete(Unit) }
            val account = accountSubscriptions(
                signedIn = true,
                subscriptions = DelayedYouTubeSubscriptions(openGate, listOf(CHANNEL)),
            )
            account.refresh()
            advanceUntilIdle()
            assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

            val handleOnly = MediaSource.VideoChannel(
                id = SourceId("https://www.youtube.com/@somehandle"),
                title = "Handle Only",
                channelUrl = HttpUrl.of("https://www.youtube.com/@somehandle"),
                artworkUrl = null,
            )
            assertFalse(account.setSubscribed(handleOnly, subscribed = true))
            assertEquals(
                listOf(CHANNEL.title, "Handle Only"),
                account.channels.value.map { it.title },
            )

            try {
                SubscriptionsExport.awaitChannels(account)
                fail("a list holding a change YouTube never saw must fail the export")
            } catch (expected: SubscriptionsExport.ExportException) {
                assertTrue(expected.message.orEmpty().contains("partly"))
            }
        }

    /** A subscribe write that only settles once the test opens the gate. */
    private class GatedYouTubeActions(
        private val gate: CompletableDeferred<ActionResult>,
    ) : YouTubeActions {
        override suspend fun setSubscribed(channelId: String, subscribed: Boolean): ActionResult = gate.await()

        override suspend fun rating(videoId: String): VideoRating? = null

        override suspend fun setPlaylistSaved(playlistId: String, saved: Boolean): ActionResult = ActionResult.Success

        override suspend fun setRating(videoId: String, rating: VideoRating): ActionResult = ActionResult.Success

        override suspend fun setSavedToWatchLater(videoId: String, saved: Boolean): ActionResult = ActionResult.Success

        override suspend fun postComment(videoId: String, text: String): ActionResult = ActionResult.Success
    }

    /** Subscribe writes answered one by one: each call waits on the next gate in the script. */
    private class ScriptedYouTubeActions(
        private val gates: List<CompletableDeferred<ActionResult>>,
    ) : YouTubeActions {
        private var calls = 0

        override suspend fun setSubscribed(channelId: String, subscribed: Boolean): ActionResult =
            gates[calls++].await()

        override suspend fun rating(videoId: String): VideoRating? = null

        override suspend fun setPlaylistSaved(playlistId: String, saved: Boolean): ActionResult = ActionResult.Success

        override suspend fun setRating(videoId: String, rating: VideoRating): ActionResult = ActionResult.Success

        override suspend fun setSavedToWatchLater(videoId: String, saved: Boolean): ActionResult = ActionResult.Success

        override suspend fun postComment(videoId: String, text: String): ActionResult = ActionResult.Success
    }

    @Test
    fun `a failed subscribe does not clobber a list a refresh published while the write was in flight`() = runTest {
        var nowMs = CLOCK_START_MS
        val writeGate = CompletableDeferred<ActionResult>()
        val openGate = CompletableDeferred<Unit>().apply { complete(Unit) }
        val account = accountSubscriptions(
            signedIn = true,
            subscriptions = SequencedYouTubeSubscriptions(listOf(CHANNEL), openGate, listOf(CHANNEL, THIRD_CHANNEL)),
            actions = GatedYouTubeActions(writeGate),
            now = { nowMs },
        )
        account.refresh()
        advanceUntilIdle()
        assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

        val write = async { account.setSubscribed(OTHER_CHANNEL.asSource(), subscribed = true) }
        runCurrent()
        assertEquals(
            listOf(CHANNEL.title, OTHER_CHANNEL.title),
            account.channels.value.map { it.title },
        )

        // Past the freshness window, so this refresh really does refetch — and what it
        // publishes while the write is still in flight is YouTube's current truth.
        nowMs += PAST_FRESHNESS_MS
        account.refresh()
        advanceUntilIdle()
        assertEquals(
            listOf(CHANNEL.title, THIRD_CHANNEL.title),
            account.channels.value.map { it.title },
        )

        writeGate.complete(ActionResult.Failure("write failed"))
        assertFalse(write.await())
        assertEquals(
            "the revert undoes the failed edit only; the refreshed list survives it",
            listOf(CHANNEL.title, THIRD_CHANNEL.title),
            account.channels.value.map { it.title },
        )
    }

    @Test
    fun `a failed unsubscribe does not resurrect a channel a refresh saw leave while the write was in flight`() =
        runTest {
            var nowMs = CLOCK_START_MS
            val writeGate = CompletableDeferred<ActionResult>()
            val openGate = CompletableDeferred<Unit>().apply { complete(Unit) }
            val account = accountSubscriptions(
                signedIn = true,
                subscriptions = SequencedYouTubeSubscriptions(listOf(CHANNEL), openGate, emptyList()),
                actions = GatedYouTubeActions(writeGate),
                now = { nowMs },
            )
            account.refresh()
            advanceUntilIdle()
            assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

            val write = async { account.setSubscribed(CHANNEL.asSource(), subscribed = false) }
            runCurrent()
            assertEquals(emptyList<String>(), account.channels.value.map { it.title })

            // The write has in fact landed on YouTube's side, despite the failure it
            // is about to report, and a refresh past the window says so: the channel
            // is gone from the published list too, for the same reason.
            nowMs += PAST_FRESHNESS_MS
            account.refresh()
            advanceUntilIdle()
            assertEquals(emptyList<String>(), account.channels.value.map { it.title })

            writeGate.complete(ActionResult.Failure("write failed"))
            assertFalse(write.await())
            assertEquals(
                "a load published after the edit, so the revert leaves the channel gone",
                emptyList<String>(),
                account.channels.value.map { it.title },
            )
        }

    @Test
    fun `a failed subscribe does not remove a channel a refresh saw join while the write was in flight`() =
        runTest {
            var nowMs = CLOCK_START_MS
            val writeGate = CompletableDeferred<ActionResult>()
            val openGate = CompletableDeferred<Unit>().apply { complete(Unit) }
            val account = accountSubscriptions(
                signedIn = true,
                subscriptions = SequencedYouTubeSubscriptions(
                    listOf(CHANNEL),
                    openGate,
                    listOf(CHANNEL, OTHER_CHANNEL),
                ),
                actions = GatedYouTubeActions(writeGate),
                now = { nowMs },
            )
            account.refresh()
            advanceUntilIdle()
            assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

            val write = async { account.setSubscribed(OTHER_CHANNEL.asSource(), subscribed = true) }
            runCurrent()
            assertEquals(
                listOf(CHANNEL.title, OTHER_CHANNEL.title),
                account.channels.value.map { it.title },
            )

            // Same shape, mirrored: the write landed on YouTube's side despite the
            // failure it is about to report, and the refresh publishes the channel
            // as a member in its own right.
            nowMs += PAST_FRESHNESS_MS
            account.refresh()
            advanceUntilIdle()
            assertEquals(
                listOf(CHANNEL.title, OTHER_CHANNEL.title),
                account.channels.value.map { it.title },
            )

            writeGate.complete(ActionResult.Failure("write failed"))
            assertFalse(write.await())
            assertEquals(
                "a load published after the edit, so the revert leaves the channel in",
                listOf(CHANNEL.title, OTHER_CHANNEL.title),
                account.channels.value.map { it.title },
            )
        }

    @Test
    fun `a successful subscribe is re-applied over a list a refresh published while the write was in flight`() =
        runTest {
            var nowMs = CLOCK_START_MS
            val writeGate = CompletableDeferred<ActionResult>()
            val openGate = CompletableDeferred<Unit>().apply { complete(Unit) }
            val account = accountSubscriptions(
                signedIn = true,
                subscriptions = SequencedYouTubeSubscriptions(listOf(CHANNEL), openGate, listOf(CHANNEL)),
                actions = GatedYouTubeActions(writeGate),
                now = { nowMs },
            )
            account.refresh()
            advanceUntilIdle()
            assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

            val write = async { account.setSubscribed(OTHER_CHANNEL.asSource(), subscribed = true) }
            runCurrent()
            assertEquals(
                listOf(CHANNEL.title, OTHER_CHANNEL.title),
                account.channels.value.map { it.title },
            )

            // The refresh fetched before the write landed, so the list it publishes
            // still shows the membership from before the edit — and overwrites the
            // optimistic edit with it.
            nowMs += PAST_FRESHNESS_MS
            account.refresh()
            advanceUntilIdle()
            assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

            writeGate.complete(ActionResult.Success)
            assertTrue(write.await())
            assertEquals(
                "the write succeeded, so its membership is the truth the list must show",
                listOf(CHANNEL.title, OTHER_CHANNEL.title),
                account.channels.value.map { it.title },
            )
        }

    @Test
    fun `a successful unsubscribe is re-applied over a list a refresh published while the write was in flight`() =
        runTest {
            var nowMs = CLOCK_START_MS
            val writeGate = CompletableDeferred<ActionResult>()
            val openGate = CompletableDeferred<Unit>().apply { complete(Unit) }
            val both = listOf(CHANNEL, OTHER_CHANNEL)
            val account = accountSubscriptions(
                signedIn = true,
                subscriptions = SequencedYouTubeSubscriptions(both, openGate, both),
                actions = GatedYouTubeActions(writeGate),
                now = { nowMs },
            )
            account.refresh()
            advanceUntilIdle()
            assertEquals(
                listOf(CHANNEL.title, OTHER_CHANNEL.title),
                account.channels.value.map { it.title },
            )

            val write = async { account.setSubscribed(OTHER_CHANNEL.asSource(), subscribed = false) }
            runCurrent()
            assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

            // Mirrored: the refresh's list still holds the channel the edit is
            // removing, and publishing it brings the channel back.
            nowMs += PAST_FRESHNESS_MS
            account.refresh()
            advanceUntilIdle()
            assertEquals(
                listOf(CHANNEL.title, OTHER_CHANNEL.title),
                account.channels.value.map { it.title },
            )

            writeGate.complete(ActionResult.Success)
            assertTrue(write.await())
            assertEquals(
                "the write succeeded, so its membership is the truth the list must show",
                listOf(CHANNEL.title),
                account.channels.value.map { it.title },
            )
        }

    @Test
    fun `a subscribe whose answer arrives after a later unsubscribe does not put the channel back`() = runTest {
        var nowMs = CLOCK_START_MS
        val firstGate = CompletableDeferred<ActionResult>()
        val openGate = CompletableDeferred<Unit>().apply { complete(Unit) }
        val answered = CompletableDeferred<ActionResult>().apply { complete(ActionResult.Success) }
        val account = accountSubscriptions(
            signedIn = true,
            subscriptions = SequencedYouTubeSubscriptions(listOf(CHANNEL), openGate, listOf(CHANNEL)),
            actions = ScriptedYouTubeActions(listOf(firstGate, answered)),
            now = { nowMs },
        )
        account.refresh()
        advanceUntilIdle()
        assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

        val first = async { account.setSubscribed(OTHER_CHANNEL.asSource(), subscribed = true) }
        runCurrent()
        assertEquals(
            listOf(CHANNEL.title, OTHER_CHANNEL.title),
            account.channels.value.map { it.title },
        )

        // The user changes their mind while the first answer is still out: the
        // unsubscribe is written and succeeds, superseding the subscribe.
        val second = async { account.setSubscribed(OTHER_CHANNEL.asSource(), subscribed = false) }
        advanceUntilIdle()
        assertTrue(second.await())
        assertEquals(listOf(CHANNEL.title), account.channels.value.map { it.title })

        // A refresh confirms the settled state. Then the first answer arrives,
        // late and successful — it must not replay its edit over the newer one.
        nowMs += PAST_FRESHNESS_MS
        account.refresh()
        advanceUntilIdle()
        firstGate.complete(ActionResult.Success)
        assertTrue(first.await())
        assertEquals(
            "the later edit superseded this write, so its success changes nothing",
            listOf(CHANNEL.title),
            account.channels.value.map { it.title },
        )
    }

    @Test
    fun `a subscribe answered after the account changed does not land in the new account's list`() = runTest {
        var nowMs = CLOCK_START_MS
        val writeGate = CompletableDeferred<ActionResult>()
        val openGate = CompletableDeferred<Unit>().apply { complete(Unit) }
        val store = InMemoryTokenStore(TOKENS)
        val account = YouTubeAccount(FakeYouTubeAuth(), store, nowEpochSeconds = { 0 })
        val subscriptions = AccountSubscriptions(
            SequencedYouTubeSubscriptions(listOf(CHANNEL), openGate, listOf(THIRD_CHANNEL)),
            GatedYouTubeActions(writeGate),
            account,
            CoroutineScope(StandardTestDispatcher(testScheduler)),
            { nowMs },
        )
        subscriptions.refresh()
        advanceUntilIdle()
        assertEquals(listOf(CHANNEL.title), subscriptions.channels.value.map { it.title })

        val write = async { subscriptions.setSubscribed(OTHER_CHANNEL.asSource(), subscribed = true) }
        runCurrent()
        assertEquals(
            listOf(CHANNEL.title, OTHER_CHANNEL.title),
            subscriptions.channels.value.map { it.title },
        )

        // Another account takes the slot, and its own list is what now stands.
        store.save(TOKENS.copy(refreshToken = RefreshToken("someone-else")))
        nowMs += PAST_FRESHNESS_MS
        subscriptions.refresh()
        advanceUntilIdle()
        assertEquals(listOf(THIRD_CHANNEL.title), subscriptions.channels.value.map { it.title })

        writeGate.complete(ActionResult.Success)
        assertTrue(write.await())
        assertEquals(
            "the write belonged to the previous account; the new account's list is not its to edit",
            listOf(THIRD_CHANNEL.title),
            subscriptions.channels.value.map { it.title },
        )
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

    /** The [MediaSource.VideoChannel] a [SubscribedChannel] lands in the account list as. */
    private fun SubscribedChannel.asSource() = MediaSource.VideoChannel(
        id = SourceId(channelUrl.value),
        title = title,
        channelUrl = channelUrl,
        artworkUrl = avatarUrl,
    )

    private fun TestScope.accountSubscriptions(
        signedIn: Boolean,
        subscriptions: YouTubeSubscriptions,
        actions: YouTubeActions = FakeYouTubeActions(),
        now: () -> Long = System::currentTimeMillis,
    ): AccountSubscriptions {
        val account = YouTubeAccount(
            FakeYouTubeAuth(),
            InMemoryTokenStore(if (signedIn) TOKENS else null),
            nowEpochSeconds = { 0 },
        )
        return AccountSubscriptions(
            subscriptions,
            actions,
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

        val THIRD_CHANNEL = SubscribedChannel(
            channelId = "UCcccccccccccccccccccccc",
            title = "Third Channel",
            channelUrl = requireNotNull(SubscribedChannel.channelUrlFor("UCcccccccccccccccccccccc")),
            avatarUrl = null,
        )
    }
}
