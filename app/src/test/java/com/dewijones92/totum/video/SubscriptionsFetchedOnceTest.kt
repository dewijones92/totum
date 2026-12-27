package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.actions.ActionResult
import com.dewijones92.totum.innertube.actions.YouTubeActions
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1,594 channels over two pages is not a thing to fetch twice for no reason.
 *
 * Two unrelated callers ask for the list — `AppContainer` at launch, `VideosViewModel` around the
 * Videos tab — and in report 0.1.383 both fired 21 seconds apart, so the whole list came down
 * twice in one 96-second session. The second told us nothing the first had not.
 *
 * The freshness window must not get in the way of the cases where the answer has genuinely
 * changed, which is why signing in and out force it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SubscriptionsFetchedOnceTest {

    private val dispatcher = StandardTestDispatcher()
    private var clock = 1_000L
    private var listCalls = 0

    private val subscriptions = object : YouTubeSubscriptions {
        override suspend fun list(): SubscriptionsResult {
            listCalls++
            return SubscriptionsResult.Success(
                listOf(
                    SubscribedChannel(
                        channelId = "UCwarfronts",
                        title = "WharfFronts",
                        channelUrl = HttpUrl.of("https://www.youtube.com/channel/UCwarfronts"),
                        avatarUrl = null,
                    ),
                ),
            )
        }
    }

    /** Signed in until a test clears the store, which is what signing out actually does. */
    private val tokens = InMemoryTokenStore(OAuthTokens(AccessToken("at"), RefreshToken("rt"), Long.MAX_VALUE))
    private val account = YouTubeAccount(FakeYouTubeAuth(), tokens, nowEpochSeconds = { 0 })

    /**
     * Its own scope over the test dispatcher, NOT `backgroundScope`: background work is background
     * precisely so `advanceUntilIdle` does not wait for it, and a coroutine that never gets
     * dispatched looks exactly like the code under test doing nothing.
     */
    private fun subs() = AccountSubscriptions(
        subscriptions = subscriptions,
        actions = FakeYouTubeActions(),
        account = account,
        scope = CoroutineScope(dispatcher),
        now = { clock },
    )

    @Test
    fun `launch and tab entry together fetch the list once`() = runTest(dispatcher) {
        val subs = subs()

        subs.refresh()
        advanceUntilIdle()
        clock += 21_000 // the gap in the real report
        subs.refresh()
        advanceUntilIdle()

        assertEquals(1, listCalls)
    }

    private fun channel(id: String) = SubscribedChannel(
        channelId = id,
        title = id,
        channelUrl = HttpUrl.of("https://www.youtube.com/channel/$id"),
        avatarUrl = null,
    )

    private fun answering(actions: YouTubeActions = FakeYouTubeActions(), answer: () -> SubscriptionsResult) =
        AccountSubscriptions(
            subscriptions = object : YouTubeSubscriptions {
                override suspend fun list(): SubscriptionsResult = answer()
            },
            actions = actions,
            account = account,
            scope = CoroutineScope(dispatcher),
            now = { clock },
        )

    private fun AccountSubscriptions.titles() = channels.value.map { it.title }

    @Test
    fun `a read that was cut short keeps the channels already held, and is still marked as partly read`() =
        runTest(dispatcher) {
            var answer = SubscriptionsResult.Success(listOf(channel("UCa"), channel("UCb"), channel("UCc")))
            val subs = answering { answer }
            subs.refresh()
            advanceUntilIdle()

            answer = SubscriptionsResult.Success(listOf(channel("UCnew"), channel("UCb")), complete = false)
            subs.refresh(force = true)
            advanceUntilIdle()

            assertEquals(listOf("UCnew", "UCb", "UCa", "UCc"), subs.titles())
            assertFalse(subs.channelsComplete)
        }

    @Test
    fun `a complete read still removes a channel that was unfollowed elsewhere`() = runTest(dispatcher) {
        var answer = SubscriptionsResult.Success(listOf(channel("UCa"), channel("UCb")))
        val subs = answering { answer }
        subs.refresh()
        advanceUntilIdle()

        answer = SubscriptionsResult.Success(listOf(channel("UCb")), complete = false)
        subs.refresh(force = true)
        advanceUntilIdle()
        assertEquals(listOf("UCb", "UCa"), subs.titles())

        answer = SubscriptionsResult.Success(listOf(channel("UCb")))
        subs.refresh(force = true)
        advanceUntilIdle()

        assertEquals(listOf("UCb"), subs.titles())
        assertTrue(subs.channelsComplete)
    }

    @Test
    fun `a channel YouTube has not accepted yet is not kept as one it already had`() = runTest(dispatcher) {
        val refusal = CompletableDeferred<Unit>()
        val actions = object : YouTubeActions by FakeYouTubeActions() {
            override suspend fun setSubscribed(channelId: String, subscribed: Boolean): ActionResult {
                refusal.await()
                return ActionResult.Failure("refused")
            }
        }
        var answer = SubscriptionsResult.Success(listOf(channel("UCa")))
        val subs = answering(actions) { answer }
        subs.refresh()
        advanceUntilIdle()
        val asked = source("UCasked", "Asked")
        val write = async { subs.setSubscribed(asked, subscribed = true) }
        runCurrent()
        assertTrue(subs.isSubscribed(asked.id))

        answer = SubscriptionsResult.Success(listOf(channel("UCb")), complete = false)
        subs.refresh(force = true)
        advanceUntilIdle()
        refusal.complete(Unit)
        advanceUntilIdle()

        assertFalse(write.await())
        assertEquals(listOf("UCb", "UCa"), subs.titles())
    }

    /** Two callers at the same instant must not both start a fetch either. */
    @Test
    fun `two refreshes at once do not both fetch`() = runTest(dispatcher) {
        val subs = subs()

        subs.refresh()
        subs.refresh()
        advanceUntilIdle()

        assertEquals(1, listCalls)
    }

    /** Once the window has passed, it is allowed to be current again. */
    @Test
    fun `after the window it refetches`() = runTest(dispatcher) {
        val subs = subs()

        subs.refresh()
        advanceUntilIdle()
        clock += 120_000
        subs.refresh()
        advanceUntilIdle()

        assertEquals(2, listCalls)
    }

    /** Signing in changes the answer, so the age of the last one is beside the point. */
    @Test
    fun `a forced refresh ignores the window`() = runTest(dispatcher) {
        val subs = subs()

        subs.refresh()
        advanceUntilIdle()
        subs.refresh(force = true)
        advanceUntilIdle()

        assertEquals(2, listCalls)
    }

    /**
     * A feed coming back signed-out wants one boolean, not 1,594 channels. Three call sites were
     * paying the whole fetch to learn it.
     */
    @Test
    fun `re-checking the account does not refetch the list when nothing changed`() = runTest(dispatcher) {
        val subs = subs()
        subs.refresh()
        advanceUntilIdle()

        subs.recheckSignedIn()
        advanceUntilIdle()

        assertEquals(1, listCalls)
    }

    /** But when it HAS changed, the list must follow — a stale list is worse than a slow one. */
    @Test
    fun `re-checking does reload when the account has actually signed out`() = runTest(dispatcher) {
        val subs = subs()
        subs.refresh()
        advanceUntilIdle()

        tokens.clear()
        subs.recheckSignedIn()
        advanceUntilIdle()

        assertEquals("signed out means the list is emptied, not refetched", 1, listCalls)
        assertEquals(emptyList<Any>(), subs.channels.value)
        assertEquals(false, subs.signedIn.value)
    }

    /** A transient failure must not buy a minute of silence — the next caller should try again. */
    @Test
    fun `a failed fetch does not start the freshness window`() = runTest(dispatcher) {
        var fail = true
        val flaky = object : YouTubeSubscriptions {
            override suspend fun list(): SubscriptionsResult {
                listCalls++
                return if (fail) SubscriptionsResult.Failure("no network") else SubscriptionsResult.Success(emptyList())
            }
        }
        val subs = AccountSubscriptions(flaky, FakeYouTubeActions(), account, CoroutineScope(dispatcher)) { clock }

        subs.refresh()
        advanceUntilIdle()
        fail = false
        subs.refresh()
        advanceUntilIdle()

        assertEquals(2, listCalls)
    }

    @Test
    fun `the list counts as loaded only once a fetch has succeeded`() = runTest(dispatcher) {
        val subs = subs()
        assertEquals(false, subs.loaded.value)

        subs.refresh()
        advanceUntilIdle()

        assertEquals(true, subs.loaded.value)
    }

    @Test
    fun `a failed fetch leaves the list not loaded`() = runTest(dispatcher) {
        val failing = object : YouTubeSubscriptions {
            override suspend fun list(): SubscriptionsResult = SubscriptionsResult.Failure("no network")
        }
        val subs = AccountSubscriptions(failing, FakeYouTubeActions(), account, CoroutineScope(dispatcher)) { clock }

        subs.refresh()
        advanceUntilIdle()

        assertEquals(true, subs.signedIn.value)
        assertEquals(false, subs.loaded.value)
    }

    @Test
    fun `signing out forgets that the list was loaded`() = runTest(dispatcher) {
        val subs = subs()
        subs.refresh()
        advanceUntilIdle()

        tokens.clear()
        subs.recheckSignedIn()
        advanceUntilIdle()

        assertEquals(false, subs.loaded.value)
    }

    /**
     * A load can be answered "signed out" for a session that no longer holds the account:
     * `YouTubeAccount.accessToken` answers exactly that when the session was replaced
     * mid-refresh, while the successor's credentials sit in the slot untouched. Treating
     * that answer as a sign-out would clear the NEW account's state and report it signed
     * out — and because a sign-in during a load joins that load rather than starting one,
     * nothing would ever fetch the new account's list.
     */
    @Test
    fun `a signed-out answer for a replaced session loads for the new account instead of clearing it`() =
        runTest(dispatcher) {
            var calls = 0
            val swapping = object : YouTubeSubscriptions {
                override suspend fun list(): SubscriptionsResult {
                    calls++
                    return if (calls == 1) {
                        tokens.save(
                            OAuthTokens(AccessToken("at2"), RefreshToken("someone-else"), Long.MAX_VALUE),
                        )
                        SubscriptionsResult.SignedOut
                    } else {
                        SubscriptionsResult.Success(listOf(channel("UCother", "Other")))
                    }
                }
            }
            val subs = AccountSubscriptions(
                swapping,
                FakeYouTubeActions(),
                account,
                CoroutineScope(dispatcher),
            ) { clock }

            subs.refresh()
            advanceUntilIdle()

            assertEquals("the spent load is replaced by one for the session now holding the account", 2, calls)
            assertEquals(true, subs.signedIn.value)
            assertEquals(listOf("Other"), subs.channels.value.map { it.title })
        }

    /** The stale-Success twin: the list that lands belongs to an account that is gone. */
    @Test
    fun `a list landing for a replaced session is dropped and the current one is fetched`() = runTest(dispatcher) {
        var calls = 0
        val swapping = object : YouTubeSubscriptions {
            override suspend fun list(): SubscriptionsResult {
                calls++
                return if (calls == 1) {
                    tokens.save(
                        OAuthTokens(AccessToken("at2"), RefreshToken("someone-else"), Long.MAX_VALUE),
                    )
                    SubscriptionsResult.Success(listOf(channel("UCfirst", "First")))
                } else {
                    SubscriptionsResult.Success(listOf(channel("UCother", "Other")))
                }
            }
        }
        val subs = AccountSubscriptions(swapping, FakeYouTubeActions(), account, CoroutineScope(dispatcher)) { clock }

        subs.refresh()
        advanceUntilIdle()

        assertEquals(2, calls)
        assertEquals(listOf("Other"), subs.channels.value.map { it.title })
        assertEquals(account.sessionStamp(), subs.channelsSession)
    }

    /**
     * The third obsolete answer: a load that FAILS for a session since replaced has
     * still spent the one load the sign-in asked for. Without a successor, the new
     * account's list is never fetched — the old list stays within its freshness
     * window, so even a caller that refreshes is told there is nothing to wait for.
     */
    @Test
    fun `a failed load for a replaced session still loads for the current one`() = runTest(dispatcher) {
        var calls = 0
        val swapping = object : YouTubeSubscriptions {
            override suspend fun list(): SubscriptionsResult {
                calls++
                return if (calls == 1) {
                    tokens.save(
                        OAuthTokens(AccessToken("at2"), RefreshToken("someone-else"), Long.MAX_VALUE),
                    )
                    SubscriptionsResult.Failure("no network")
                } else {
                    SubscriptionsResult.Success(listOf(channel("UCother", "Other")))
                }
            }
        }
        val subs = AccountSubscriptions(swapping, FakeYouTubeActions(), account, CoroutineScope(dispatcher)) { clock }

        subs.refresh()
        advanceUntilIdle()

        assertEquals("the spent load is replaced by one for the session now holding the account", 2, calls)
        assertEquals(listOf("Other"), subs.channels.value.map { it.title })
        assertEquals(account.sessionStamp(), subs.channelsSession)
    }

    /**
     * The load a sign-in starts through [AccountSubscriptions.recheckSignedIn] must be
     * the load [AccountSubscriptions.refresh] joins: started directly, it is invisible
     * to the coalescing, so a caller asking mid-flight starts a second fetch over the
     * same account (or, inside the freshness window, is told there is nothing to wait
     * for while the list has not in fact landed).
     */
    @Test
    fun `a sign-in reload is the load a refresh joins, not a second fetch`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val gated = object : YouTubeSubscriptions {
            override suspend fun list(): SubscriptionsResult {
                calls++
                gate.await()
                return SubscriptionsResult.Success(listOf(channel("UCother", "Other")))
            }
        }
        tokens.clear()
        val subs = AccountSubscriptions(gated, FakeYouTubeActions(), account, CoroutineScope(dispatcher)) { clock }
        tokens.save(OAuthTokens(AccessToken("at"), RefreshToken("rt"), Long.MAX_VALUE))

        subs.recheckSignedIn()
        runCurrent()
        val joined = subs.refresh()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, calls)
        assertTrue("the refresh joined the sign-in load rather than finding nothing to wait for", joined != null)
        assertEquals(listOf("Other"), subs.channels.value.map { it.title })
    }

    /**
     * An Unfollow confirmation can outlive the channel it names: a refresh removes the
     * channel while the dialog is open, the user confirms, the write fails. The revert
     * must not resurrect a channel this edit never removed.
     */
    @Test
    fun `a failed unsubscribe does not resurrect a channel that was not in the list`() = runTest(dispatcher) {
        val actions = FakeYouTubeActions(result = ActionResult.Failure("no network"))
        val subs = AccountSubscriptions(subscriptions, actions, account, CoroutineScope(dispatcher)) { clock }
        subs.refresh()
        advanceUntilIdle()

        val ghost = MediaSource.VideoChannel(
            id = SourceId("https://www.youtube.com/channel/UCghost"),
            title = "Ghost",
            channelUrl = HttpUrl.of("https://www.youtube.com/channel/UCghost"),
            artworkUrl = null,
        )

        assertEquals(false, subs.setSubscribed(ghost, subscribed = false))
        assertEquals(listOf("WharfFronts"), subs.channels.value.map { it.title })
    }

    /** The mirror image: a failed subscribe must not delete a channel that was already there. */
    @Test
    fun `a failed subscribe does not remove a channel that was already in the list`() = runTest(dispatcher) {
        val actions = FakeYouTubeActions(result = ActionResult.Failure("no network"))
        val subs = AccountSubscriptions(subscriptions, actions, account, CoroutineScope(dispatcher)) { clock }
        subs.refresh()
        advanceUntilIdle()

        assertEquals(false, subs.setSubscribed(subs.channels.value.single(), subscribed = true))
        assertEquals(listOf("WharfFronts"), subs.channels.value.map { it.title })
    }

    /**
     * Two overlapping edits of one channel whose writes BOTH fail: the unsubscribe
     * recorded the subscribe's optimistic entry as its own prior state, so reverting
     * each write in turn would restore that entry and leave the channel subscribed
     * even though neither write succeeded. The batch resolution must leave the
     * channel as it was before either edit: absent.
     */
    @Test
    fun `when a subscribe and an unsubscribe of one channel both fail the channel stays unsubscribed`() =
        runTest(dispatcher) {
            val actions = SequencedYouTubeActions(2)
            val subs = AccountSubscriptions(subscriptions, actions, account, CoroutineScope(dispatcher)) { clock }
            subs.refresh()
            advanceUntilIdle()

            val other = MediaSource.VideoChannel(
                id = SourceId("https://www.youtube.com/channel/UCother"),
                title = "Other",
                channelUrl = HttpUrl.of("https://www.youtube.com/channel/UCother"),
                artworkUrl = null,
            )
            val subscribe = async { subs.setSubscribed(other, subscribed = true) }
            runCurrent()
            actions.awaitWriteStarted(0)
            val unsubscribe = async { subs.setSubscribed(other, subscribed = false) }
            runCurrent()
            actions.awaitWriteStarted(1)

            actions.completeWrite(1, ActionResult.Failure("no network"))
            assertEquals(false, unsubscribe.await())
            actions.completeWrite(0, ActionResult.Failure("no network"))
            assertEquals(false, subscribe.await())

            assertEquals(listOf("WharfFronts"), subs.channels.value.map { it.title })
        }

    /**
     * The other half of the batch rule: the newest SUCCESSFUL write is the truth,
     * so a newer edit that fails must not undo an older edit that succeeded — the
     * channel stays subscribed.
     */
    @Test
    fun `a failed unsubscribe does not undo a subscribe that already succeeded`() = runTest(dispatcher) {
        val actions = SequencedYouTubeActions(2)
        val subs = AccountSubscriptions(subscriptions, actions, account, CoroutineScope(dispatcher)) { clock }
        subs.refresh()
        advanceUntilIdle()

        val other = MediaSource.VideoChannel(
            id = SourceId("https://www.youtube.com/channel/UCother"),
            title = "Other",
            channelUrl = HttpUrl.of("https://www.youtube.com/channel/UCother"),
            artworkUrl = null,
        )
        val subscribe = async { subs.setSubscribed(other, subscribed = true) }
        runCurrent()
        actions.awaitWriteStarted(0)
        val unsubscribe = async { subs.setSubscribed(other, subscribed = false) }
        runCurrent()
        actions.awaitWriteStarted(1)

        actions.completeWrite(0, ActionResult.Success)
        assertEquals(true, subscribe.await())
        actions.completeWrite(1, ActionResult.Failure("no network"))
        assertEquals(false, unsubscribe.await())

        assertEquals(listOf("WharfFronts", "Other"), subs.channels.value.map { it.title })
    }

    /**
     * A write whose coroutine is cancelled while YouTube is still being asked
     * never returns an answer — but its batch must still settle. Left
     * unsettled, the batch's outstanding count never reaches zero, the
     * optimistic membership is never resolved, and the in-flight count the
     * export waits on is decremented over a list still holding a change
     * YouTube never made.
     */
    @Test
    fun `a cancelled write still settles its batch`() = runTest(dispatcher) {
        val actions = SequencedYouTubeActions(2)
        val subs = AccountSubscriptions(subscriptions, actions, account, CoroutineScope(dispatcher)) { clock }
        subs.refresh()
        advanceUntilIdle()

        val other = source("UCother", "Other")
        val write = async { subs.setSubscribed(other, subscribed = true) }
        runCurrent()
        actions.awaitWriteStarted(0)
        assertEquals(listOf("WharfFronts", "Other"), subs.channels.value.map { it.title })
        assertEquals(1, subs.writesInFlight.value)

        write.cancel()
        advanceUntilIdle()

        assertEquals(
            "a cancelled write leaves the list as it was before the edit",
            listOf("WharfFronts"),
            subs.channels.value.map { it.title },
        )
        assertEquals(0, subs.writesInFlight.value)

        val retry = async { subs.setSubscribed(other, subscribed = true) }
        runCurrent()
        actions.awaitWriteStarted(1)
        actions.completeWrite(1, ActionResult.Failure("no network"))
        assertEquals(false, retry.await())
        assertEquals(
            "a later edit still resolves after the cancelled one",
            listOf("WharfFronts"),
            subs.channels.value.map { it.title },
        )
    }

    /**
     * Two overlapping opposite edits answered OUT of order: the unsubscribe
     * (the newer edit) is answered first, the subscribe second. The batch
     * resolution leaves the channel unsubscribed — the newest edit is the
     * truth — and a load that was fetching throughout must publish the same
     * answer when it lands. Recording the last ANSWER as the completed edit
     * would lay the subscribe over the fetched list and resurrect the channel.
     */
    @Test
    fun `a load landing after out-of-order answers keeps the newest edit, not the last answer`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            val fetch = GatedSecondFetch(
                first = listOf(channel("UCwarfronts", "WharfFronts")),
                gate = gate,
                later = listOf(channel("UCwarfronts", "WharfFronts"), channel("UCother", "Other")),
            )
            val actions = SequencedYouTubeActions(2)
            val subs = AccountSubscriptions(fetch, actions, account, CoroutineScope(dispatcher)) { clock }
            subs.refresh()
            advanceUntilIdle()

            subs.refresh(force = true)
            runCurrent()

            val other = source("UCother", "Other")
            val subscribe = async { subs.setSubscribed(other, subscribed = true) }
            runCurrent()
            actions.awaitWriteStarted(0)
            val unsubscribe = async { subs.setSubscribed(other, subscribed = false) }
            runCurrent()
            actions.awaitWriteStarted(1)

            actions.completeWrite(1, ActionResult.Success)
            assertEquals(true, unsubscribe.await())
            actions.completeWrite(0, ActionResult.Success)
            assertEquals(true, subscribe.await())
            assertEquals(listOf("WharfFronts"), subs.channels.value.map { it.title })

            gate.complete(Unit)
            advanceUntilIdle()

            assertEquals(
                "the overlay keeps the newest edit, not the last answer",
                listOf("WharfFronts"),
                subs.channels.value.map { it.title },
            )
        }

    /**
     * An edit made under one account must not be resolved by the next
     * account's batch. The first account's write is still in flight when the
     * account changes; the new account's edit of the same channel opens its
     * OWN batch, so its success lands in its own list — and the old account's
     * late success lands nowhere.
     */
    @Test
    fun `an edit after an account change is not resolved by the previous account's batch`() =
        runTest(dispatcher) {
            val fetch = GatedSecondFetch(
                first = listOf(channel("UCwarfronts", "WharfFronts")),
                gate = CompletableDeferred(Unit),
                later = listOf(channel("UCthird", "Third")),
            )
            val actions = SequencedYouTubeActions(2)
            val subs = AccountSubscriptions(fetch, actions, account, CoroutineScope(dispatcher)) { clock }
            subs.refresh()
            advanceUntilIdle()

            val other = source("UCother", "Other")
            val first = async { subs.setSubscribed(other, subscribed = true) }
            runCurrent()
            actions.awaitWriteStarted(0)

            tokens.save(OAuthTokens(AccessToken("at2"), RefreshToken("someone-else"), Long.MAX_VALUE))
            val second = async { subs.setSubscribed(other, subscribed = true) }
            runCurrent()
            actions.awaitWriteStarted(1)

            subs.refresh(force = true)
            advanceUntilIdle()
            assertEquals(listOf("Third"), subs.channels.value.map { it.title })

            actions.completeWrite(1, ActionResult.Success)
            assertEquals(true, second.await())
            assertEquals(
                "the new account's own edit stands in its list",
                listOf("Third", "Other"),
                subs.channels.value.map { it.title },
            )

            actions.completeWrite(0, ActionResult.Success)
            assertEquals(true, first.await())
            assertEquals(
                "the replaced account's late success changes nothing",
                listOf("Third", "Other"),
                subs.channels.value.map { it.title },
            )
        }

    /**
     * A refresh that publishes while an edit is in flight rebases the edit's
     * batch onto the published list: the publication is not a reason to leave
     * a LATER failed edit standing. Here both writes fail — one answered
     * either side of the publication — and the channel must end as the
     * published list had it: absent.
     */
    @Test
    fun `a failed edit made after a refresh published is still reverted`() = runTest(dispatcher) {
        val actions = SequencedYouTubeActions(2)
        val subs = AccountSubscriptions(subscriptions, actions, account, CoroutineScope(dispatcher)) { clock }
        subs.refresh()
        advanceUntilIdle()

        val other = source("UCother", "Other")
        val first = async { subs.setSubscribed(other, subscribed = true) }
        runCurrent()
        actions.awaitWriteStarted(0)
        assertEquals(listOf("WharfFronts", "Other"), subs.channels.value.map { it.title })

        subs.refresh(force = true)
        advanceUntilIdle()
        assertEquals(listOf("WharfFronts"), subs.channels.value.map { it.title })

        val second = async { subs.setSubscribed(other, subscribed = true) }
        runCurrent()
        actions.awaitWriteStarted(1)
        assertEquals(listOf("WharfFronts", "Other"), subs.channels.value.map { it.title })

        actions.completeWrite(0, ActionResult.Failure("no network"))
        assertEquals(false, first.await())
        actions.completeWrite(1, ActionResult.Failure("no network"))
        assertEquals(false, second.await())

        assertEquals(
            "both writes failed, so the channel is not subscribed",
            listOf("WharfFronts"),
            subs.channels.value.map { it.title },
        )
    }

    /**
     * Answers the first fetch at once and holds every later one on [gate], so a
     * test can settle writes while a load is mid-fetch and then let it land.
     */
    private class GatedSecondFetch(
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
     * Hands out one gate per write, in call order, so a test can hold several
     * writes in flight at once and settle them in any order it chooses.
     */
    private class SequencedYouTubeActions(count: Int) : com.dewijones92.totum.innertube.actions.YouTubeActions {
        private val gates = List(count) { CompletableDeferred<ActionResult>() }
        private val started = List(count) { CompletableDeferred<Unit>() }
        private var calls = 0

        suspend fun awaitWriteStarted(index: Int) = started[index].await()

        fun completeWrite(index: Int, result: ActionResult) {
            gates[index].complete(result)
        }

        override suspend fun setSubscribed(channelId: String, subscribed: Boolean): ActionResult {
            val index = calls++
            started[index].complete(Unit)
            return gates[index].await()
        }

        override suspend fun rating(videoId: String) = null

        override suspend fun setRating(
            videoId: String,
            rating: com.dewijones92.totum.innertube.actions.VideoRating,
        ): ActionResult = ActionResult.Success

        override suspend fun setSavedToWatchLater(videoId: String, saved: Boolean): ActionResult =
            ActionResult.Success

        override suspend fun setPlaylistSaved(playlistId: String, saved: Boolean): ActionResult =
            ActionResult.Success

        override suspend fun postComment(videoId: String, text: String): ActionResult = ActionResult.Success
    }

    private fun channel(id: String, title: String) = SubscribedChannel(
        channelId = id,
        title = title,
        channelUrl = HttpUrl.of("https://www.youtube.com/channel/$id"),
        avatarUrl = null,
    )

    private fun source(id: String, title: String) = MediaSource.VideoChannel(
        id = SourceId("https://www.youtube.com/channel/$id"),
        title = title,
        channelUrl = HttpUrl.of("https://www.youtube.com/channel/$id"),
        artworkUrl = null,
    )
}
