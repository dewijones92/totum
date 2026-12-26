package com.dewijones92.totum.data.search

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.data.torrent.TorrentCategory
import com.dewijones92.totum.data.torrent.TorrentLink
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.innertube.music.MusicAlbumRef
import com.dewijones92.totum.innertube.music.MusicArtistRef
import com.dewijones92.totum.innertube.music.MusicSong
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** A non-blank search query. */
@JvmInline
public value class SearchQuery(public val value: String) {
    init {
        require(value.isNotBlank()) { "search query must not be blank" }
    }
}

/**
 * One search seam for every pillar: a source turns a query into [SearchHit]s.
 * Implementations exist for the podcast directory and for video search;
 * the UI renders all hits the same way and never knows which backend answered.
 */
public fun interface SearchSource {
    /**
     * [after] continues a previous page; null starts a fresh search.
     *
     * A directory that answers in one shot (iTunes) returns [Page.last], and that is a
     * complete answer rather than a special case — which is what lets one infinite
     * scroll serve both pillars.
     *
     * No default for [after]: this stays a `fun interface` so a test can supply a source
     * as a lambda, and Kotlin forbids defaults on the abstract method of one.
     */
    public suspend fun search(query: SearchQuery, limit: Int, after: PageToken?): SearchOutcome

    public fun updates(query: SearchQuery, limit: Int): Flow<SearchOutcome> = flow { emit(search(query, limit, null)) }
}

public sealed interface SearchOutcome {
    public data class Success(
        val page: Page<SearchHit>,
        val stillWaitingFor: List<String> = emptyList(),
        val notes: List<String> = emptyList(),
    ) : SearchOutcome
    public data class Failure(val detail: String, val slow: Boolean = false) : SearchOutcome
}

/** Something a search found; the variant determines its action. */
public sealed interface SearchHit {
    public val title: String
    public val subtitle: String?
    public val artworkUrl: HttpUrl?

    /**
     * A torrent, played by asking the home server to stream it.
     *
     * The third pillar-ish thing search can return, and deliberately NOT a fourth pillar: it
     * resolves to an ordinary HTTP media URL, so once playing it is indistinguishable from a
     * podcast episode. [seeders] and [sizeBytes] are carried because with torrents they are the
     * whole basis for choosing between twenty results of the same film.
     */
    public data class Torrent(
        override val title: String,
        override val subtitle: String?,
        override val artworkUrl: HttpUrl?,
        /** Handed to the server to add; a link via an indexer becomes a magnet when chosen. */
        public val link: TorrentLink,
        public val seeders: Int,
        public val sizeBytes: Long,
        public val indexer: String?,
        public val trust: List<String> = emptyList(),
        public val flagged: Boolean = false,
        public val resolution: String? = null,
        public val trusted: Boolean = false,
        public val category: TorrentCategory = TorrentCategory.ANY,
    ) : SearchHit

    /**
     * A song from YouTube Music.
     *
     * **Not a fourth pillar**, for exactly the reason [Torrent] is not a third: a song's id is an
     * ordinary YouTube `videoId`, so it plays, queues, downloads and goes offline through the
     * machinery that already exists. What earns it its own variant is only what it KNOWS — an
     * artist, an album and an exact duration, where a video knows an uploader and a view count —
     * and a row that showed "Nora Simmons" where the album should be would be a worse row.
     */
    public data class Song(public val song: MusicSong) : SearchHit {
        override val title: String get() = song.title

        /** The artist and the album, which together tell two recordings of one song apart. */
        override val subtitle: String? get() = listOfNotNull(
            song.artist,
            song.album
        ).joinToString(" • ").ifBlank { null }
        override val artworkUrl: HttpUrl? get() = song.thumbnailUrl
        val watchUrl: HttpUrl get() = song.watchUrl
        val durationSeconds: Long? get() = song.durationSeconds
        val artist: String? get() = song.artist
        val album: String? get() = song.album
        val playsText: String? get() = song.playsText
    }

    public data class Album(public val ref: MusicAlbumRef) : SearchHit {
        override val title: String get() = ref.title
        override val subtitle: String? get() = listOfNotNull(ref.artist, ref.year).joinToString(" • ").ifBlank { null }
        override val artworkUrl: HttpUrl? get() = ref.thumbnailUrl
    }

    public data class Artist(public val ref: MusicArtistRef) : SearchHit {
        override val title: String get() = ref.name
        override val subtitle: String? get() = ref.subtitle
        override val artworkUrl: HttpUrl? get() = ref.thumbnailUrl
    }

    public data class Book(
        override val title: String,
        override val subtitle: String?,
        override val artworkUrl: HttpUrl?,
        val feedUrl: HttpUrl,
        val identifier: String,
        val librivox: Boolean,
    ) : SearchHit

    public data class Programme(
        override val title: String,
        override val subtitle: String?,
        override val artworkUrl: HttpUrl?,
        val feedUrl: HttpUrl,
        val pid: String,
    ) : SearchHit

    /** A row of the 📥 Yours tab: an item you can play, or a Jellyfin series you can open. */
    public sealed interface YoursHit : SearchHit {
        public val places: Set<YourPlace>
        public val sortKey: String
    }

    /**
     * Something you already have, wherever it is: on this phone, at home, in the Jellyfin library.
     *
     * Not a fourth pillar: it carries the [playable] each place already hands out, so it plays, queues and goes
     * offline through the machinery that exists. [places] says where, because the same film can be in two places at
     * once and the row must say so rather than list it twice.
     */
    public data class Yours(
        public val playable: PlayableItem,
        override val places: Set<YourPlace>,
    ) : YoursHit {
        override val title: String get() = playable.item.title
        override val subtitle: String? get() = playable.item.author
        override val artworkUrl: HttpUrl? get() = playable.item.thumbnailUrl
        override val sortKey: String get() = playable.item.id.value
    }

    /** A Jellyfin series whose name matched: a folder, so it opens its page rather than playing. */
    public data class YoursSeries(
        public val id: String,
        override val title: String,
        public val year: Int?,
        override val artworkUrl: HttpUrl?,
    ) : YoursHit {
        override val subtitle: String? get() = year?.toString()
        override val places: Set<YourPlace> get() = setOf(YourPlace.JELLYFIN)
        override val sortKey: String get() = "jellyfin-series:$id"
    }

    /** A subscribable podcast feed. */
    public data class Podcast(
        override val title: String,
        override val subtitle: String?,
        override val artworkUrl: HttpUrl?,
        val feedUrl: HttpUrl,
    ) : SearchHit

    /** A playable video (stream resolved on demand via the extraction engine). */
    public data class Video(
        override val title: String,
        override val subtitle: String?,
        override val artworkUrl: HttpUrl?,
        val watchUrl: HttpUrl,
        val durationSeconds: Long?,
        /** How the source renders the upload date ("1 year ago"); null when unknown. */
        val publishedText: String? = null,
        /** How the source renders the view count ("1.2M views"); null when unknown. */
        val viewsText: String? = null,
        /** Behind a channel membership — it will not play or download without one. */
        val membersOnly: Boolean = false,
        /**
         * The uploader's channel page, when the source named it. Becomes
         * [com.dewijones92.totum.domain.MediaItem.sourceUrl], so "go to channel" from a search
         * result is instant instead of costing a full extraction to discover.
         */
        val channelUrl: HttpUrl? = null,
        val kind: MediaContentKind = MediaContentKind.STANDARD,
    ) : SearchHit
}

public fun SearchHit.Podcast.toSource(): MediaSource.PodcastFeed = MediaSource.PodcastFeed(
    id = MediaSource.PodcastFeed.idFor(feedUrl),
    title = title,
    feedUrl = feedUrl,
    artworkUrl = artworkUrl,
)

public fun SearchHit.Book.toSource(): MediaSource.PodcastFeed = MediaSource.PodcastFeed(
    id = MediaSource.PodcastFeed.idFor(feedUrl),
    title = title,
    feedUrl = feedUrl,
    artworkUrl = artworkUrl,
)

public fun SearchHit.Programme.toSource(): MediaSource.PodcastFeed = MediaSource.PodcastFeed(
    id = MediaSource.PodcastFeed.idFor(feedUrl),
    title = title,
    feedUrl = feedUrl,
    artworkUrl = artworkUrl,
)

public fun SearchHit.Programme.asPodcast(): SearchHit.Podcast = SearchHit.Podcast(
    title = title,
    subtitle = subtitle,
    artworkUrl = artworkUrl,
    feedUrl = feedUrl,
)
