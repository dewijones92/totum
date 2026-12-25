package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.youTubeChannelId
import com.dewijones92.totum.innertube.actions.ActionResult
import com.dewijones92.totum.innertube.actions.YouTubeActions
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.subscriptions.SubscribedChannel
import com.dewijones92.totum.innertube.subscriptions.SubscriptionsResult
import com.dewijones92.totum.innertube.subscriptions.YouTubeSubscriptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The signed-in account's subscribed channels, read LIVE from YouTube — there
 * is no local mirror. This is the SmartTube model: sign in and your
 * subscriptions ARE your YouTube subscriptions; subscribing or unsubscribing
 * writes straight to YouTube and updates this list optimistically. Signed out,
 * the list is empty. Both the Videos tab's channel row and a channel page's
 * subscribe state read this one flow, so there is a single source of truth.
 */
class AccountSubscriptions(
    private val subscriptions: YouTubeSubscriptions,
    private val actions: YouTubeActions,
    private val account: YouTubeAccount,
    private val scope: CoroutineScope,
    /** Injected so the freshness window is testable without waiting in real time. */
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _channels = MutableStateFlow<List<MediaSource.VideoChannel>>(emptyList())
    val channels: StateFlow<List<MediaSource.VideoChannel>> = _channels.asStateFlow()

    private val _signedIn = MutableStateFlow(false)

    /** Whether the account is signed in, updated on each [refresh]; drives the feed UI. */
    val signedIn: StateFlow<Boolean> = _signedIn.asStateFlow()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /**
     * The [YouTubeAccount.sessionStamp] of the session the current channel list
     * belongs to; null while the list is empty or has never landed. A list and
     * the account that produced it can drift apart across a sign-out/sign-in
     * (a load started under one account can finish after another has taken
     * over), so a consumer handing the list to someone else — the subscriptions
     * export — compares this against the account's current stamp first.
     */
    var channelsSession: String? = null
        private set

    /**
     * Whether the current channel list is known to be the whole list. A fetch that
     * read some pages and then failed still publishes what it read — the UI is
     * better served by a short list than by none — but it publishes it as partial,
     * and a consumer handing the list onward (the subscriptions export) refuses a
     * partial list rather than presenting it as the account's subscriptions.
     */
    var channelsComplete: Boolean = false
        private set

    private var loading: Deferred<SubscriptionsResult>? = null
    private var loadedAtMs = 0L

    /**
     * Bumped every time the list is replaced wholesale — a load publishing, or a
     * sign-out clearing it. An edit batch notes the reading when it opens: if it
     * has moved by the time the batch resolves, a list published after the edits
     * began is standing, and that list is YouTube's truth as of its publication —
     * the batch's resolution defers to it except for a write that succeeded (see
     * [EditBatch]).
     */
    private var listPublications = 0

    /**
     * The [completionSequence] reading the most recent publishing load started
     * with. A batch resolution asks it whether a load that published while the
     * batch was open already accounts for the batch's newest success: a
     * publication whose fetch began AFTER that success completed is taken to
     * reflect it, so the success has been published and the batch defers to
     * the published list; one that began before it has not seen it, so the
     * success still stands over the publication.
     */
    private var lastPublishCompletionsAtStart = 0L

    /** Numbers the edits as they start; a batch keeps the newest successful one's number. */
    private var editSequence = 0L

    /** The unsettled edits per channel, resolved together when the last of them settles. */
    private val editBatches = mutableMapOf<SourceId, EditBatch>()

    /**
     * Numbers the writes as they COMPLETE, and remembers the newest successful
     * write per channel — newest by the order the edits STARTED, not the order
     * their answers arrived. Two overlapping opposite edits can be answered out
     * of order, and the last ANSWER is not the truth: the newest edit is, and
     * it is the same truth a batch resolution applies (see [EditBatch]), so
     * the overlay and the resolution can never publish different membership
     * for the same confirmed edits. A load whose fetch began before a write
     * completed can publish the membership from before that write — the write
     * is the newer truth — so a publishing load re-applies the writes that
     * completed while it was fetching (see [withCompletedEdits]) and forgets
     * the ones its fetch began after.
     */
    private var completionSequence = 0L
    private val completedEdits = mutableMapOf<SourceId, CompletedEdit>()

    private val _writesInFlight = MutableStateFlow(0)

    /**
     * Subscription writes sent to YouTube and not yet answered. The list holds
     * their optimistic membership meanwhile, so a consumer handing the list
     * onward (the subscriptions export) waits for this to reach zero rather
     * than handing over a change YouTube has not confirmed.
     */
    val writesInFlight: StateFlow<Int> = _writesInFlight.asStateFlow()

    /**
     * One channel's unsettled edits, resolved together when the last of them
     * settles (see [resolveBatch]). [baseline] is the channel's entry before
     * the batch's first edit (null: it was not in the list);
     * [publicationsAtOpen] and [sessionAtOpen] are the readings the resolution
     * is judged against. Both are `var` because a load that publishes while
     * the batch is open REBASES the batch onto the list it published (see
     * [publishLoad]): from then on the published list is the membership the
     * batch started from, and a resolution that still compared against the
     * pre-publication readings would mistake that publication for one the
     * batch must defer to wholesale — leaving a failed edit standing in the
     * very list the load fetched from YouTube.
     */
    private class EditBatch(
        var baseline: MediaSource.VideoChannel?,
        var publicationsAtOpen: Int,
        val sessionAtOpen: String?,
    ) {
        var outstanding: Int = 0

        /** The starting number of the newest write in the batch that succeeded; 0 = none has. */
        var newestSuccessEdit: Long = 0L
        var newestSuccessSubscribed: Boolean = false
        var newestSuccessEntry: MediaSource.VideoChannel? = null

        /**
         * The completion number of that same write. One number cannot serve
         * both questions the resolution asks: which write is newest is a
         * question about START order, but whether a publication already
         * reflects the write is a question about when it COMPLETED relative
         * to the fetch — so the batch carries both.
         */
        var newestSuccessCompletion: Long = 0L
    }

    /** A write YouTube has answered successfully, remembered for loads whose fetch overlapped it. */
    private data class CompletedEdit(
        val completion: Long,
        val session: String?,
        val subscribed: Boolean,
        val entry: MediaSource.VideoChannel,
        /** The starting number of the edit this records; see [completedEdits]. */
        val edit: Long,
    )

    /** The stamp of the session currently holding the account slot; see [channelsSession]. */
    suspend fun currentSessionStamp(): String? = account.sessionStamp()

    /**
     * Reloads the live subscription list (on launch, on sign-in/out). Never blocks.
     *
     * Coalesced, because there are two unrelated callers and they collide. `AppContainer` refreshes
     * at launch and `VideosViewModel` refreshes when the Videos tab is entered — in report 0.1.383
     * that was **1,594 channels over two pages, fetched twice, 21 seconds apart**, and the second
     * one told us nothing the first had not. A load already running is joined rather than repeated,
     * and a list this fresh is left alone.
     *
     * [force] is for sign-in and sign-out, where the answer has genuinely changed and the age of
     * the last one is beside the point.
     *
     * Returns the load a caller can wait on: the one already running, or the one just started.
     * Null when the list is fresh enough that no load was started — there is nothing to wait for.
     * A caller that needs the list a refresh asked for (the subscriptions export) joins this load,
     * because [loaded] alone cannot say it: a list loaded earlier stays "loaded" while a refresh
     * over it is still running, so waiting on the flag would hand over the previous list. The load
     * is a [Deferred] so that caller can also hear HOW the load ended — a load that failed is not
     * the same answer as a list that landed, and silently exporting around a failure is how an
     * export comes to be missing every channel while reporting success.
     */
    fun refresh(force: Boolean = false): Deferred<SubscriptionsResult>? {
        val running = loading
        if (running?.isActive == true) {
            Diag.log("subs", "refresh already running — joining it instead of fetching again")
            return running
        }
        val age = now() - loadedAtMs
        if (!force && loadedAtMs != 0L && age < FRESH_FOR_MS) {
            Diag.log("subs", "list is ${age}ms old, inside the ${FRESH_FOR_MS}ms window — not refetching")
            return null
        }
        val started = scope.async { reload() }
        loading = started
        return started
    }

    /**
     * Re-checks whether the account is still signed in, WITHOUT refetching the channel list
     * unless the answer has actually changed.
     *
     * This is what a feed coming back `SignedOut` mid-session actually wants: the question is
     * "is the token still good?", and the 1,594-channel fetch was a side effect of the only
     * method that asked it. Three call sites in `VideosViewModel` were paying for the list to
     * learn one boolean.
     */
    fun recheckSignedIn() {
        scope.launch {
            val signed = account.isSignedIn()
            if (signed == _signedIn.value) {
                Diag.log("subs", "still signedIn=$signed — no need to refetch the channel list")
                return@launch
            }
            Diag.log("subs", "signedIn changed to $signed")
            _signedIn.value = signed
            if (signed) refresh(force = true) else signedOut()
        }
    }

    private suspend fun reload(): SubscriptionsResult {
        val signed = account.isSignedIn()
        _signedIn.value = signed
        if (!signed) {
            signedOut()
            return SubscriptionsResult.SignedOut
        }
        val sessionAtStart = account.sessionStamp()
        val completionsAtStart = completionSequence
        return when (val result = subscriptions.list()) {
            is SubscriptionsResult.Success -> {
                // The fetch can take seconds, and the account can change underneath it —
                // a sign-out, or a different account signing in. Publishing then would put
                // the previous account's channels forward as the current one's, and the
                // subscriptions export would hand them to whoever the user shares with.
                // A list is only published by the session that asked for it.
                if (account.sessionStamp() == sessionAtStart) {
                    publishLoad(result, sessionAtStart, completionsAtStart)
                } else {
                    Diag.log(
                        "subs",
                        "the account changed while the channel list was loading — " +
                            "dropping the list that came back instead of publishing it",
                    )
                    reloadForCurrentSession()
                }
                result
            }
            SubscriptionsResult.SignedOut -> {
                // This answer can belong to a session that has already been replaced:
                // accessToken() answers SignedOut for a superseded session while the
                // successor's credentials sit in the slot untouched. Clearing then
                // would empty the new account's state and report it signed out, so
                // only a SignedOut for the session this load started under is one.
                if (account.sessionStamp() == sessionAtStart) {
                    _signedIn.value = false
                    signedOut()
                } else {
                    Diag.log(
                        "subs",
                        "the signed-out answer belonged to a replaced session — leaving the " +
                            "current account's state alone and loading for it instead",
                    )
                    reloadForCurrentSession()
                }
                result
            }
            is SubscriptionsResult.Failure -> {
                // Transient for the session that asked — keep what we have, and the
                // next caller may try again straight away. But a load that failed
                // for a session since replaced has still spent the one load the
                // sign-in asked for, and nothing else will fetch the current
                // session's list, so it queues its replacement like the other
                // answers do.
                if (account.sessionStamp() != sessionAtStart) {
                    Diag.log(
                        "subs",
                        "the failed load belonged to a replaced session — " +
                            "loading for the current one instead",
                    )
                    reloadForCurrentSession()
                }
                result
            }
        }
    }

    /**
     * A load that ended for a session no longer holding the account has spent the
     * one load the sign-in asked for: [refresh] joins a running load rather than
     * starting another, so nothing else will fetch the current session's list.
     * Queue its replacement once this load has settled — calling [refresh] from
     * inside it would only join it again. Forced, because the session has
     * genuinely changed, which is what the force flag is for.
     */
    private fun reloadForCurrentSession() {
        val spent = loading
        scope.launch {
            spent?.join()
            refresh(force = true)
        }
    }

    private fun signedOut() {
        _channels.value = emptyList()
        listPublications++
        _loaded.value = false
        channelsSession = null
        channelsComplete = false
    }

    /**
     * Publishes a load's list for the session that asked for it: the fetched
     * channels with the writes that completed while it fetched laid over them
     * (see [withCompletedEdits]), stamped with the session and the fetch's
     * completeness for the consumers that check them before handing the list on.
     */
    private fun publishLoad(
        result: SubscriptionsResult.Success,
        sessionAtStart: String?,
        completionsAtStart: Long,
    ) {
        _channels.value = withCompletedEdits(
            withHeldIfCutShort(result, sessionAtStart),
            completionsAtStart,
            sessionAtStart,
        )
        listPublications++
        lastPublishCompletionsAtStart = completionsAtStart
        // A batch still open across this publication is rebased onto the list
        // just published — the list WITH the completed edits laid over it, so
        // the batch's new baseline already reflects every write this
        // publication accounts for. Only this session's batches: a replaced
        // session's batch keeps the readings it opened with, and its
        // resolution's session check is what keeps it off this list.
        for ((id, open) in editBatches) {
            if (open.sessionAtOpen == sessionAtStart) {
                open.baseline = _channels.value.firstOrNull { it.id == id }
                open.publicationsAtOpen = listPublications
            }
        }
        _loaded.value = true
        channelsSession = sessionAtStart
        channelsComplete = result.complete
        Diag.log(
            "subs",
            "account channels=${result.channels.size} complete=${result.complete} shown=${_channels.value.size} " +
                "withAvatar=${result.channels.count { it.avatarUrl != null }}",
        )
        // Stamped only on success, so a transient failure does not buy silence for a
        // minute — the next caller should be allowed to try again straight away.
        loadedAtMs = now()
    }

    private fun withHeldIfCutShort(
        result: SubscriptionsResult.Success,
        sessionAtStart: String?,
    ): List<MediaSource.VideoChannel> {
        val read = result.channels.map { it.toSource() }
        if (result.complete || channelsSession != sessionAtStart) return read
        val unanswered = editBatches.filterValues { it.sessionAtOpen == sessionAtStart }
        val held = _channels.value.filterNot { it.id in unanswered } + unanswered.values.mapNotNull { batch ->
            if (batch.newestSuccessEdit == 0L) {
                batch.baseline
            } else {
                batch.newestSuccessEntry.takeIf { batch.newestSuccessSubscribed }
            }
        }
        val listed = read.mapTo(HashSet()) { it.id }
        val kept = held.filterNot { it.id in listed }
        Diag.warn(
            "subs",
            "dewidebug the channel list was cut short at ${read.size}; ${kept.size} channel(s) already held are kept " +
                "and the list stays marked as partly read",
        )
        return read + kept
    }

    /**
     * Lays the writes that completed while a load was fetching over the list it
     * fetched: the fetch began before those writes landed on YouTube, so its
     * membership for their channels is older than the writes, and the writes
     * are the truth the published list must show. Without this the opposite
     * ordering of the in-flight case escapes every guard: the load's fetch
     * reads the old membership, the write lands and settles, and only then
     * does the load publish — stamping the pre-write membership fresh and
     * complete for a recipient (the export) to hand on. Only writes belonging
     * to this load's own session are laid over it — another session's channel
     * must never be added to this account's list. Writes the fetch began
     * after are forgotten here: a fetch is taken to reflect every write that
     * completed before it started.
     */
    private fun withCompletedEdits(
        fetched: List<MediaSource.VideoChannel>,
        completionsAtStart: Long,
        sessionAtStart: String?,
    ): List<MediaSource.VideoChannel> {
        var published = fetched
        for ((id, completed) in completedEdits) {
            val present = published.any { it.id == id }
            val completedDuringFetch = completed.completion > completionsAtStart &&
                completed.session == sessionAtStart
            if (completedDuringFetch && present != completed.subscribed) {
                published = if (completed.subscribed) {
                    published + completed.entry
                } else {
                    published.filterNot { it.id == id }
                }
                Diag.log(
                    "subs",
                    "a load published the membership from before a write that completed while " +
                        "it was fetching — the write's membership stands",
                )
            }
        }
        completedEdits.values.removeAll { it.completion <= completionsAtStart }
        return published
    }

    fun isSubscribed(id: SourceId): Boolean = _channels.value.any { it.id == id }

    /**
     * Subscribes to / unsubscribes from [source] on YouTube, updating the list
     * optimistically and resolving the edit when its write settles. A channel
     * URL without a `/channel/<id>` can't be mirrored to the account, so it
     * only updates the in-memory list. Returns whether the write actually
     * persisted to the account (false when it failed, or when there was no
     * channel id to write).
     *
     * Edits to one channel are resolved as a batch (see [EditBatch] and
     * [resolveBatch]): rapid toggles of the same channel produce overlapping
     * writes whose answers can arrive in any order, and no single answer knows
     * the whole story — the newest successful write is the truth, and if every
     * write failed, the membership from before the batch is the truth.
     * Resolving each write on its own lets the answers contradict each other:
     * an unsubscribe records the subscribe's optimistic entry as its own
     * "prior" state, so when both writes fail, reverting each in turn restores
     * that entry and the channel ends up subscribed despite neither write
     * succeeding.
     *
     * The resolution defers to a list a load published while the batch was
     * open — that list is YouTube's truth as of its publication, and it may
     * even reflect a write from this batch that YouTube applied despite a
     * failure answer. The one exception is a successful write the publication
     * predates: the write is newer truth than the list the load fetched, so
     * its membership is applied over the published list — within the session
     * the batch belongs to, and only that.
     */
    suspend fun setSubscribed(source: MediaSource.VideoChannel, subscribed: Boolean): Boolean {
        val channelId = source.channelId()
        if (channelId == null) {
            // No /channel/<id> to write to: the optimistic update is the whole edit.
            _channels.update { list ->
                val without = list.filterNot { it.id == source.id }
                if (subscribed) without + source else without
            }
            // The list now holds a membership YouTube has never seen and this
            // edit will never settle, so it is no longer known to be the
            // account's whole list: a consumer handing it onward must refuse
            // it until a load makes it whole again.
            channelsComplete = false
            return false
        }
        // The session stamp is read BEFORE the batch state is captured, and
        // nothing suspends between the capture and the optimistic update:
        // token storage reads switch dispatchers, and a load publishing during
        // that suspension would otherwise be mistaken for one that landed
        // after the edit, so a failed write's resolution would defer to it and
        // leave the failed membership standing.
        val sessionAtEdit = account.sessionStamp()
        val openBatch = editBatches[source.id]
        if (openBatch != null && openBatch.sessionAtOpen != sessionAtEdit) {
            // The open batch belongs to a session that no longer holds the
            // account: its edits were the previous account's writes, and this
            // edit — the current account's — must not be resolved by that
            // batch's session check or its stale outstanding count. The old
            // batch is retired here; its writes still settle against it, and
            // closeBatch's identity check keeps that settlement from touching
            // this session's batch or list.
            Diag.log(
                "subs",
                "an edit opened its own batch: the open one belonged to a replaced session",
            )
            editBatches.remove(source.id)
        }
        val batch = editBatches.getOrPut(source.id) {
            EditBatch(
                baseline = _channels.value.firstOrNull { it.id == source.id },
                publicationsAtOpen = listPublications,
                sessionAtOpen = sessionAtEdit,
            )
        }
        batch.outstanding++
        val edit = ++editSequence
        _channels.update { list ->
            val without = list.filterNot { it.id == source.id }
            if (subscribed) without + source else without
        }
        // Counted from before the write until after the batch resolution has
        // been applied: [writesInFlight] reaching zero must mean the list
        // already shows the write's outcome, not merely that YouTube answered.
        _writesInFlight.update { it + 1 }
        try {
            val ok = actions.setSubscribed(channelId, subscribed) is ActionResult.Success
            if (ok) {
                // The completion number is taken for EVERY success, but the
                // remembered entry is only replaced by a NEWER edit: two
                // overlapping opposite edits answered out of order must leave
                // the newest edit's membership recorded, or the overlay in
                // [withCompletedEdits] and the batch resolution would publish
                // different membership for the same confirmed edits. The batch
                // records the same completion, so a resolution can ask whether
                // a publication already reflects this success.
                val completion = ++completionSequence
                val recorded = completedEdits[source.id]
                if (recorded == null || edit > recorded.edit) {
                    completedEdits[source.id] =
                        CompletedEdit(completion, sessionAtEdit, subscribed, source, edit)
                }
                if (edit > batch.newestSuccessEdit) {
                    batch.newestSuccessEdit = edit
                    batch.newestSuccessSubscribed = subscribed
                    batch.newestSuccessEntry = source
                    batch.newestSuccessCompletion = completion
                }
            }
            return ok
        } finally {
            // The batch is settled however the write ended — answered, failed,
            // thrown, or CANCELLED. A cancelled write (its coroutine torn down
            // while YouTube was still being asked) never reaches a return, and
            // settling only on the answered paths would abandon the batch: its
            // outstanding count never reaches zero, the optimistic membership
            // is never resolved, and a consumer waiting on [writesInFlight]
            // could be handed a list holding a change YouTube never made.
            // NonCancellable because the settlement itself suspends (a
            // resolution re-reads the session) and the caller may already be
            // cancelled; the count is decremented only after it, preserving
            // the invariant above.
            try {
                withContext(NonCancellable) {
                    batch.outstanding--
                    if (batch.outstanding == 0) resolveBatch(source, batch)
                }
            } finally {
                _writesInFlight.update { it - 1 }
            }
        }
    }

    /**
     * Settles a closed [EditBatch]: works out the membership the list should
     * show for the channel and applies it. The membership is the batch's
     * newest successful write's, applied over whatever list is standing; if no
     * write in the batch succeeded it is the baseline's — unless a load
     * published while the batch was open, in which case the published list is
     * fresher truth than the baseline and is left exactly alone.
     *
     * Where a successful write must be laid over a published list, the session
     * is re-read before anything is applied — the read suspends (token storage
     * switches dispatchers), and edits arriving meanwhile join this batch
     * rather than opening a new one, so [closeBatch] only lets the resolution
     * through if the batch is still the channel's batch and still closed when
     * the read returns; otherwise the edits that extended it resolve it when
     * they settle. Nothing suspends between that check and the update. The
     * session check itself is what keeps one account's write off another's
     * list: a list since published for a different account must never gain
     * this session's channel, stamped as that account's own.
     */
    private suspend fun resolveBatch(source: MediaSource.VideoChannel, batch: EditBatch) {
        val publishedMeanwhile = listPublications != batch.publicationsAtOpen
        // Whether the batch's newest success still stands over a list published
        // while the batch was open. A publication accounts for a success only
        // when its fetch began after the success completed — the same rule
        // [withCompletedEdits] lays the overlay by — so a success no
        // publication accounts for is newer truth than any published list,
        // while one a publication does account for has already been published:
        // the list standing is that publication's (overlaid) answer, and
        // re-applying the success over it would resurrect an older edit
        // against a newer load.
        val successStands = batch.newestSuccessEdit > 0L &&
            batch.newestSuccessCompletion > lastPublishCompletionsAtStart
        if (successStands && publishedMeanwhile) {
            val sessionNow = account.sessionStamp()
            if (sessionNow == null || sessionNow != batch.sessionAtOpen) {
                Diag.log(
                    "subs",
                    "a successful edit was not reapplied: the account changed while it was in flight",
                )
                closeBatch(source, batch)
                return
            }
        }
        if (!closeBatch(source, batch)) return
        val target: Boolean
        val entry: MediaSource.VideoChannel?
        if (successStands) {
            target = batch.newestSuccessSubscribed
            entry = batch.newestSuccessEntry
        } else if (publishedMeanwhile) {
            // No success stands over the published list, so it is left exactly
            // alone. That covers all three ways of arriving here: the
            // publication already reflects the batch's success (its fetch
            // began after the success completed); every write failed and the
            // published list is fresher truth than the baseline; or the list
            // standing belongs to another session now, whose membership the
            // baseline — this session's — must never be restored into.
            Diag.log(
                "subs",
                "a settled batch defers to the list a load published while it was open: " +
                    "that list is the fresher truth for its writes",
            )
            return
        } else {
            target = batch.baseline != null
            entry = batch.baseline
        }
        _channels.update { list ->
            val present = list.any { it.id == source.id }
            if (present == target) {
                list
            } else if (target) {
                list.filterNot { it.id == source.id } + (entry ?: source)
            } else {
                list.filterNot { it.id == source.id }
            }
        }
        Diag.log(
            "subs",
            if (batch.newestSuccessEdit > 0L) {
                "a settled batch leaves the channel " +
                    (if (target) "subscribed" else "unsubscribed") +
                    ": its newest successful write is the truth"
            } else {
                "a settled batch restores the membership from before it: none of its writes succeeded"
            },
        )
    }

    /**
     * Removes [batch] from the open batches if it is still the channel's batch
     * and still closed; false when newer edits have extended it, in which case
     * those edits resolve it when they settle.
     */
    private fun closeBatch(source: MediaSource.VideoChannel, batch: EditBatch): Boolean {
        if (editBatches[source.id] !== batch || batch.outstanding != 0) return false
        editBatches.remove(source.id)
        return true
    }

    private fun SubscribedChannel.toSource() = MediaSource.VideoChannel(
        id = SourceId(channelUrl.value),
        title = title,
        channelUrl = channelUrl,
        artworkUrl = avatarUrl,
    )

    private fun MediaSource.VideoChannel.channelId(): String? = youTubeChannelId
}

/**
 * How long a fetched list counts as current. Long enough to collapse launch-plus-tab-entry, short
 * enough that subscribing on another device shows up when you next open the tab.
 */
private const val FRESH_FOR_MS = 60_000L
