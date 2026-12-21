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
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
     * sign-out clearing it. [setSubscribed] notes the reading before its optimistic
     * edit: if it has moved by the time a failed write comes to be reverted, the
     * list now standing was published after the edit and is YouTube's truth as of
     * that publication, so the revert leaves it exactly alone.
     */
    private var listPublications = 0

    /**
     * Ownership of the per-channel edits: every [setSubscribed] call takes the
     * next number for its channel and leaves it here. A write can settle long
     * after it started — its response waited on the network while the user
     * toggled the same channel again — and only the newest edit for a channel
     * may touch the list when it settles; an older one finishing late must not
     * undo the outcome the newer edit already reached.
     */
    private var editSequence = 0L
    private val newestEditByChannel = mutableMapOf<SourceId, Long>()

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
        return when (val result = subscriptions.list()) {
            is SubscriptionsResult.Success -> {
                // The fetch can take seconds, and the account can change underneath it —
                // a sign-out, or a different account signing in. Publishing then would put
                // the previous account's channels forward as the current one's, and the
                // subscriptions export would hand them to whoever the user shares with.
                // A list is only published by the session that asked for it.
                if (account.sessionStamp() == sessionAtStart) {
                    _channels.value = result.channels.map { it.toSource() }
                    listPublications++
                    _loaded.value = true
                    channelsSession = sessionAtStart
                    channelsComplete = result.complete
                    Diag.log(
                        "subs",
                        "account channels=${result.channels.size} " +
                            "withAvatar=${result.channels.count { it.avatarUrl != null }}",
                    )
                    // Stamped only on success, so a transient failure does not buy silence for a
                    // minute — the next caller should be allowed to try again straight away.
                    loadedAtMs = now()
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

    fun isSubscribed(id: SourceId): Boolean = _channels.value.any { it.id == id }

    /**
     * Subscribes to / unsubscribes from [source] on YouTube, updating the list
     * optimistically and reverting if the write fails. A channel URL without a
     * `/channel/<id>` can't be mirrored to the account, so it only updates the
     * in-memory list. Returns whether the write actually persisted to the account
     * (false on a revert or when there was no channel id to write).
     *
     * The revert restores THIS channel's membership to what it was immediately
     * before the edit, applied to the list as it stands when the write settles —
     * never a snapshot of the whole list taken before it. A refresh can publish
     * a newer list while the write is in flight; restoring the pre-edit snapshot
     * would clobber that list while leaving its freshness stamp in place, so
     * the restored (older) list would go on being treated as current. Restoring
     * membership rather than "the opposite of the request" matters at the edges:
     * a channel that was not in the list (an Unfollow confirmation left open
     * while a refresh removed it) must not be resurrected by its failed write,
     * and one that was already in it must not be deleted by a failed subscribe.
     * Where membership already matches what it was, the entry as it stands —
     * possibly a refresh's newer copy — is left exactly alone.
     *
     * The revert only runs at all when no load has published since the edit
     * ([listPublications] unchanged). A refresh landing meanwhile is YouTube's
     * truth as of that landing — it may even reflect this very write, applied
     * on YouTube's side despite the failure answer — and restoring the pre-edit
     * membership over it would put back a channel that truth says has left, or
     * take out one it says has joined.
     *
     * A successful write has a mirror-image hazard: a load that published while
     * the write was in flight fetched its list before the write landed, so it
     * can have overwritten the optimistic edit with the membership from before
     * it — and on success nothing would ever put the edit back, leaving the
     * pre-edit membership standing under a fresh stamp for a recipient (the
     * export) to hand on. So where a load has published since the edit, the
     * edit's membership is re-applied over that list: the write is the truth
     * the list must show, and every other entry — and this channel's own newer
     * copy, where membership already matches — is left exactly as published.
     * The re-application is bounded twice over (see [reconcile]): only within
     * the session the write belongs to, and only while it is still the
     * channel's newest edit.
     */
    suspend fun setSubscribed(source: MediaSource.VideoChannel, subscribed: Boolean): Boolean {
        val prior = _channels.value.firstOrNull { it.id == source.id }
        val publicationsAtEdit = listPublications
        val sessionAtEdit = account.sessionStamp()
        val edit = ++editSequence
        newestEditByChannel[source.id] = edit
        _channels.update { list ->
            val without = list.filterNot { it.id == source.id }
            if (subscribed) without + source else without
        }
        val channelId = source.channelId() ?: return false
        val ok = actions.setSubscribed(channelId, subscribed) is ActionResult.Success
        val superseded = newestEditByChannel[source.id] != edit
        when {
            ok -> reconcile(source, subscribed, sessionAtEdit, publicationsAtEdit, superseded)
            !superseded && listPublications == publicationsAtEdit -> revert(source, prior)
            else -> Diag.log(
                "subs",
                if (superseded) {
                    "a failed edit was not reverted: a newer edit superseded it"
                } else {
                    "a failed edit was not reverted: a load published while the write was in flight"
                },
            )
        }
        return ok
    }

    /**
     * Puts a successful write's membership back over a list a load published while
     * the write was in flight — that list was fetched before the write landed, so
     * it carries the membership from before the edit. Two limits, both about whose
     * truth the standing list is: only within the session the write belongs to (a
     * list since published for a different account must never gain this session's
     * channel, stamped as that account's own), and only while this write is still
     * the channel's newest edit (a later toggle of the same channel has already
     * settled the question, and its outcome is the one the list must show).
     */
    private suspend fun reconcile(
        source: MediaSource.VideoChannel,
        subscribed: Boolean,
        sessionAtEdit: String?,
        publicationsAtEdit: Int,
        superseded: Boolean,
    ) {
        if (superseded) {
            Diag.log("subs", "a successful edit was not reapplied: a newer edit superseded it")
            return
        }
        if (listPublications == publicationsAtEdit) return
        if (sessionAtEdit == null || account.sessionStamp() != sessionAtEdit) {
            Diag.log("subs", "a successful edit was not reapplied: the account changed while it was in flight")
            return
        }
        _channels.update { list ->
            val present = list.any { it.id == source.id }
            when {
                present == subscribed -> list
                subscribed -> list + source
                else -> list.filterNot { it.id == source.id }
            }
        }
        Diag.log("subs", "reapplied a successful edit over the list a load published while it was in flight")
    }

    /** Restores [prior]'s membership after a failed write; see [setSubscribed]. */
    private fun revert(source: MediaSource.VideoChannel, prior: MediaSource.VideoChannel?) {
        _channels.update { list ->
            val present = list.any { it.id == source.id }
            when {
                present == (prior != null) -> list
                prior != null -> list.filterNot { it.id == source.id } + prior
                else -> list.filterNot { it.id == source.id }
            }
        }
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
