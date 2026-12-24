package com.dewijones92.totum.pins

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.CollectionMember
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaFilter
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asMember
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.domain.offlineCountOf
import com.dewijones92.totum.domain.offlineStanding
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn

/** What this phone knows, without asking anyone, about what is inside a pinned show or album. */
sealed interface PinHolding {
    /** Everything in it is known here: a show whose episodes are stored. */
    data class Whole(val offline: OfflineCount, val unplayed: Int) : PinHolding

    /** Only what is downloaded is known, not how many there are: an album. */
    data class OnlyHere(val songs: Int) : PinHolding
}

/**
 * Says what is inside a pinned show or album, from what is stored already. It never makes a network
 * call: an account playlist's songs and an album's full length are not kept on the phone, so for those
 * there is nothing to say.
 *
 * The counting is done off the main thread, and only when an answer could change: a download getting
 * further or a position being saved moves neither count.
 */
class PinHoldings(
    episodes: Flow<List<MediaItem>>,
    downloaded: Flow<List<DownloadedMedia>>,
    downloadStates: Flow<Map<MediaItemId, DownloadState>>,
    playStates: Flow<Map<MediaItemId, PlayState>>,
    private val scope: CoroutineScope,
    private val work: CoroutineDispatcher = Dispatchers.Default,
) {
    private val shows = episodes
        .map { all -> all.groupBy({ it.sourceId }, { it.asPlayable().asMember }) }
        .shared()

    private val standings = downloadStates
        .distinctUntilChangedBy { states -> states.mapValues { (id, state) -> offlineStanding(id, state) } }
        .shared()

    private val finished = playStates
        .map { states -> states.filterValues { !MediaFilter.UNPLAYED.accepts(it) }.keys }
        .shared()

    private val songsHere = downloaded
        .map { held -> held.mapNotNull { it.playable.item.album?.id }.groupingBy { it }.eachCount() }
        .shared()

    /** The holding of [pin] as it changes, or null for a kind of pin that has nothing to count. */
    fun of(pin: Pin): Flow<PinHolding?>? = when (pin) {
        is Pin.Show -> combine(shows, standings, finished) { members, states, played ->
            members[SourceId(pin.sourceId)]?.let { wholeOf(it, states, played) }
        }.told(pin)
        is Pin.Album -> songsHere.map { here -> here[pin.browseId]?.let(PinHolding::OnlyHere) }.told(pin)
        is Pin.Item, is Pin.Playlist, is Pin.Artist, is Pin.Radio, is Pin.Discover,
        is Pin.ShuffleAllOf, is Pin.ArtistSongs -> null
    }

    private fun wholeOf(
        members: List<CollectionMember>,
        states: Map<MediaItemId, DownloadState>,
        played: Set<MediaItemId>,
    ): PinHolding = PinHolding.Whole(offlineCountOf(members, states), members.count { it.id !in played })

    private fun Flow<PinHolding?>.told(pin: Pin): Flow<PinHolding?> = distinctUntilChanged()
        .onEach { Diag.log("pin", "the card of ${pin.key} says: ${it ?: "nothing, its contents are not stored here"}") }
        .flowOn(work)

    private fun <T> Flow<T>.shared(): SharedFlow<T> = distinctUntilChanged()
        .flowOn(work)
        .shareIn(scope, SharingStarted.WhileSubscribed(KEPT_MS), replay = 1)

    private companion object {
        const val KEPT_MS = 5_000L
    }
}
