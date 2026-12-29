package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadFacts
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf

/**
 * The app's single offline-downloads seam. Both pillars go through this:
 * how the bytes are fetched (podcast enclosure over HTTP vs. video via the
 * extraction engine) is chosen inside, behind [DownloadStrategy].
 */
@Suppress("TooManyFunctions")
public interface DownloadManager {

    public suspend fun learnFacts(resolved: MediaItem)

    /** Live state of every known download, keyed by item. */
    public fun observeDownloads(): Flow<Map<MediaItemId, DownloadState>>

    /**
     * Everything held offline, with the items themselves — both pillars. This is what an
     * offline library renders; it does not need to know which catalogue anything came from.
     */
    public fun observeDownloaded(): Flow<List<DownloadedMedia>>

    /**
     * Every download, with the item it is about, in whatever state it is in.
     *
     * The one stream a management screen needs: running, failed and finished all come from it, so
     * its sections cannot disagree with each other — and a row that is not finished can still show
     * a title, which [observeDownloads] could never do.
     */
    public fun observeRecords(): Flow<List<DownloadRecord>>

    /** State of a single item (defaults to NotDownloaded). */
    public fun observe(id: MediaItemId): Flow<DownloadState>

    /**
     * Every state change as it happens, with the item attached. A hot stream of
     * transitions rather than current state, for consumers that react to a download
     * *becoming* something — notifications — instead of rendering what it is.
     */
    public fun events(): Flow<DownloadEvent>

    /**
     * Starts downloading [item]; progress is observable via [observe]. Idempotent —
     * except that an existing **audio-only** download does not satisfy a request for
     * the full media, so asking for video after the queue auto-downloaded the audio
     * re-fetches rather than silently reporting "already downloaded".
     */
    public suspend fun download(item: PlayableItem, audioOnly: Boolean = false, maxHeight: Int? = null)

    /**
     * Fetches [item] again even though a copy that would satisfy [download] is held: what a person
     * asking for another height or kind is asking for. The held copy stays until the new one lands.
     * A download already running for the item is still not started twice.
     */
    public suspend fun replace(item: PlayableItem, audioOnly: Boolean = false, maxHeight: Int? = null)

    /**
     * For callers holding only a feed item, whose pillar is inferred from its URL. A
     * caller that already knows how the item plays should pass the [PlayableItem] — the
     * handle carries a video's stable watch URL, which is the only thing the engine can
     * re-resolve from.
     */
    public suspend fun download(item: MediaItem, audioOnly: Boolean = false, maxHeight: Int? = null): Unit =
        download(item.asPlayable(), audioOnly, maxHeight)

    /**
     * Stops a download that is still running and forgets it, partial file included.
     *
     * Distinct from [delete], which is about a file you HAVE. There was no way to stop one in
     * flight at all (Dewi, 2026-08-07) — a video started by accident held the connection and the
     * disk until it finished, and on a phone that is minutes and hundreds of megabytes.
     *
     * Cancelling something not running is a no-op rather than an error: by the time a tap arrives
     * the download may have finished, and that race must not throw.
     */
    public suspend fun cancel(id: MediaItemId)

    public suspend fun cancelAll(ids: Collection<MediaItemId>): Unit = ids.forEach { cancel(it) }

    public fun rememberCancelled(ids: Collection<MediaItemId>): Unit = Unit

    /** Returns when what [rememberCancelled] was told is on the disk, for whoever then stops the download elsewhere. */
    public suspend fun cancelsWritten(): Unit = Unit

    /**
     * Starts a failed download over.
     *
     * Its own method rather than "call download again", because a caller looking at a failed row
     * holds a [DownloadedMedia]-shaped thing, not the [PlayableItem] the original request had —
     * and the record already remembers what was asked for, including whether it was audio only.
     * Re-deriving that at the call site is how a retry silently fetches the wrong thing.
     */
    public suspend fun retry(id: MediaItemId)

    /**
     * Tries every one again over any network. Unlike [retry] it is not a yes to a film where only its sound was wanted.
     */
    public suspend fun retryAll(ids: Collection<MediaItemId>): Unit = ids.forEach { retry(it) }

    /** Tries a group again, each by the network rule it had, and it is not a yes to a film either. */
    public suspend fun retryMany(ids: Collection<MediaItemId>): Unit = ids.forEach { retry(it) }

    /** Removes the local file and forgets the download. */
    public suspend fun delete(id: MediaItemId)

    public suspend fun deleteSoon(id: MediaItemId): Unit = delete(id)

    public suspend fun noteOpened(id: MediaItemId)

    public suspend fun markUnreadable(id: MediaItemId, why: String)

    public fun retryPlans(): Flow<Map<MediaItemId, RetryPlan>> = flowOf(emptyMap())

    /** What is known about each download besides its state: who asked, which file came, how fast it goes (ADR 346). */
    public fun facts(): Flow<Map<MediaItemId, DownloadFacts>> = flowOf(emptyMap())

    public val cancelledByUser: StateFlow<Set<MediaItemId>> get() = NoItems

    public val upgradesPending: StateFlow<Set<MediaItemId>> get() = NoItems

    public val failedUpgrades: StateFlow<Map<MediaItemId, FailedUpgrade>> get() = NoFailedUpgrades

    public fun forgetCancelled(ids: Collection<MediaItemId>): Unit = Unit

    public suspend fun recoverStranded(): StrandedDownloads
}

private val NoFailedUpgrades: StateFlow<Map<MediaItemId, FailedUpgrade>> =
    MutableStateFlow(emptyMap<MediaItemId, FailedUpgrade>()).asStateFlow()

private val NoItems: StateFlow<Set<MediaItemId>> = MutableStateFlow(emptySet<MediaItemId>()).asStateFlow()
