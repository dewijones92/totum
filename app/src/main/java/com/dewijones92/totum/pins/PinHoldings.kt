package com.dewijones92.totum.pins

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.data.radio.artistKey
import com.dewijones92.totum.domain.CollectionMember
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaFilter
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.SEVERAL_ARTISTS
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asMember
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.domain.offlineCountOf
import com.dewijones92.totum.domain.offlineStanding
import com.dewijones92.totum.stars.accountPlaylistSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn

/** How much of a collection is kept here, from what this phone knows without asking anyone. */
sealed interface PinHolding {
    /** Everything in it is known: a show whose episodes are stored. */
    data class Whole(val offline: OfflineCount, val unplayed: Int, val onPi: Int = 0) : PinHolding

    /** Only the copies kept are known, not how many things there are: an album, an artist. */
    data class OnlyHere(val phone: Int, val pi: Int, val songs: Boolean) : PinHolding

    /** Put together fresh each time, so there is nothing to keep: a radio, Discover. */
    data object Streams : PinHolding

    /** What is in it is not known here, and nothing saved is known to be from it: an account's playlist. */
    data object CannotTell : PinHolding
}

/**
 * Says how much of any collection is kept, from what is stored already. It never makes a network
 * call. What is in an account playlist is not stored, so it counts what was saved from it, and when that is
 * nothing it says it cannot tell.
 *
 * The counting is done off the main thread, and only when an answer could change: a download getting
 * further or a position being saved moves neither count.
 */
class PinHoldings(
    episodes: Flow<List<MediaItem>>,
    downloaded: Flow<List<DownloadedMedia>>,
    downloadStates: Flow<Map<MediaItemId, DownloadState>>,
    playStates: Flow<Map<MediaItemId, PlayState>>,
    knowledge: Flow<PiKnowledge>,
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

    private val onPhone = downloaded
        .map { held -> held.map { HeldThing.of(it.playable.item) } }
        .shared()

    private val onPi = knowledge
        .map { known -> known.finished.map { HeldThing.of(it.item) } }
        .shared()

    private val cannotTell = flowOf(PinHolding.CannotTell)
    private val streams = flowOf(PinHolding.Streams)

    fun of(pin: Pin): Flow<PinHolding> = when (pin) {
        is Pin.Show -> show(pin)
        is Pin.Album -> counted(songs = true) { it.isOf(pin) }
        is Pin.Artist -> counted(songs = true) { it.isBy(pin.browseId, pin.name) }
        is Pin.ArtistSongs -> counted(songs = true) { it.isBy(pin.artistId, pin.artist) }
        is Pin.ShuffleAllOf ->
            if (pin.sources.isEmpty()) cannotTell else counted(songs = false) { held -> pin.sources.any(held::isFrom) }
        is Pin.Playlist -> savedFrom(pin)
        is Pin.Radio, is Pin.Discover -> streams
        is Pin.Item -> cannotTell
    }

    private fun savedFrom(playlist: Pin.Playlist): Flow<PinHolding> {
        val source = accountPlaylistSource(playlist.browseId).value
        return counted(songs = playlist.music) { it.sourceId == source }
            .map { if (it.phone + it.pi > 0) it else PinHolding.CannotTell }
    }

    private fun show(pin: Pin.Show): Flow<PinHolding> =
        combine(shows, standings, finished, onPhone, onPi) { members, states, played, phone, pi ->
            val from: (HeldThing) -> Boolean = { it.sourceId == pin.sourceId }
            members[SourceId(pin.sourceId)]
                ?.let { wholeOf(it, states, played, pi.map(HeldThing::id).toSet()) }
                ?: PinHolding.OnlyHere(phone.count(from), pi.count(from), songs = false)
        }.distinctUntilChanged().flowOn(work)

    private fun counted(songs: Boolean, isIn: (HeldThing) -> Boolean): Flow<PinHolding.OnlyHere> =
        combine(onPhone, onPi) { phone, pi -> PinHolding.OnlyHere(phone.count(isIn), pi.count(isIn), songs) }
            .distinctUntilChanged()
            .flowOn(work)

    private fun wholeOf(
        members: List<CollectionMember>,
        states: Map<MediaItemId, DownloadState>,
        played: Set<MediaItemId>,
        onPi: Set<String>,
    ): PinHolding = PinHolding.Whole(
        offline = offlineCountOf(members, states),
        unplayed = members.count { it.id !in played },
        onPi = members.count { it.id.value in onPi },
    )

    private fun <T> Flow<T>.shared(): SharedFlow<T> = distinctUntilChanged()
        .flowOn(work)
        .shareIn(scope, SharingStarted.WhileSubscribed(KEPT_MS), replay = 1)

    private companion object {
        const val KEPT_MS = 5_000L
    }
}

private data class HeldThing(
    val id: String,
    val sourceId: String,
    val albumId: String?,
    val albumTitle: String?,
    val makers: Set<String>,
) {
    fun isOf(album: Pin.Album): Boolean = if (albumId != null) albumId == album.browseId else albumTitle == album.title

    fun isBy(artistId: String?, name: String): Boolean = sourceId == artistId || artistKey(name) in makers

    fun isFrom(source: PinnedSource): Boolean =
        sourceId == source.id || (!source.feed && artistKey(source.title) in makers)

    companion object {
        fun of(item: MediaItem) =
            HeldThing(item.id.value, item.sourceId.value, item.album?.id, item.album?.title, makersOf(item.author))

        fun of(item: BackupItem) =
            HeldThing(item.itemId, item.sourceId, item.albumId, item.albumTitle, makersOf(item.author))

        private fun makersOf(author: String?): Set<String> =
            (listOf(author) + author?.split(SEVERAL_ARTISTS).orEmpty()).mapNotNull(::artistKey).toSet()
    }
}
