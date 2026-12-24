package com.dewijones92.totum.innertube.music

import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.feeds.parseClockToSeconds
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

internal object MusicPageParser {

    fun album(body: String, browseId: String): MusicAlbum? {
        val root = parseMusicRoot(body) ?: return null
        val header = root.firstObject("musicResponsiveHeaderRenderer") ?: return null
        val title = header.obj("title").text() ?: return null
        val art = header.obj("thumbnail")?.bestThumbnailUrl()
        val subtitle = header.obj("subtitle").text().orEmpty().segments()
        val strapline = header.obj("straplineTextOne")
        val artistId = strapline?.firstBrowseLink()?.takeIf { it.pageType == ARTIST_PAGE }?.browseId
        val artists = strapline.linkedRuns().artistLinks()
        val tracks = LinkedHashMap<String, MusicSong>()
        root.collectEach("musicShelfRenderer") { shelf ->
            shelf.collectEach(ROW) { row ->
                row.toSongOrNull(fallbackArt = art)?.let { song ->
                    tracks.putIfAbsent(
                        song.videoId,
                        song.copy(
                            artist = song.artist ?: strapline.text(),
                            album = song.album ?: title,
                            albumId = browseId,
                            artistId = song.artistId ?: artistId,
                            artists = song.artists.ifEmpty { artists },
                        ),
                    )
                }
            }
        }
        return MusicAlbum(
            browseId = browseId,
            title = title,
            artist = strapline.text(),
            artistBrowseId = artistId,
            year = subtitle.lastOrNull { it.isYear() },
            kind = releaseKindOf(subtitle.firstOrNull()),
            summary = header.obj("secondSubtitle").text(),
            description = header.firstObject("musicDescriptionShelfRenderer")?.obj("description").text(),
            thumbnailUrl = art,
            playlistId = root.playlistIdOfAlbum(),
            tracks = tracks.values.toList(),
            artists = artists,
        )
    }

    fun albumBrowseIdIn(body: String): String? {
        val root = parseMusicRoot(body) ?: return null
        var found: String? = null
        root.collectEach("browseEndpoint") { endpoint ->
            val id = endpoint.str("browseId")
            if (found == null && id != null && id.startsWith(ALBUM_PREFIX)) found = id
        }
        return found
    }

    fun artist(body: String, browseId: String): MusicArtist? {
        val root = parseMusicRoot(body) ?: return null
        val header = root.firstObject("musicImmersiveHeaderRenderer")
            ?: root.firstObject("musicVisualHeaderRenderer")
            ?: return null
        val name = header.obj("title").text() ?: return null
        val topShelf = root.firstObject("musicShelfRenderer")
        val topSongs = LinkedHashMap<String, MusicSong>()
        topShelf?.collectEach(ROW) { row ->
            row.toSongOrNull()?.let { topSongs.putIfAbsent(it.videoId, it.copy(artist = it.artist ?: name)) }
        }
        val shelves = ArtistShelves(name)
        root.collectEach("musicCarouselShelfRenderer", shelves::add)
        return MusicArtist(
            browseId = browseId,
            name = name,
            description = header.obj("description").text(),
            thumbnailUrl = header.obj("thumbnail")?.bestThumbnailUrl(),
            topSongs = topSongs.values.toList(),
            allSongs = topShelf?.obj("bottomEndpoint")?.firstBrowseLink()?.let { MusicListing(it.browseId, it.params) },
            allAlbums = shelves.allAlbums,
            allSingles = shelves.allSingles,
            albums = shelves.albums.distinctBy { it.browseId },
            singles = shelves.singles.distinctBy { it.browseId },
            similar = shelves.similar.distinctBy { it.browseId },
            radio = header.obj("startRadioButton")?.seed(),
            shuffle = header.obj("playButton")?.seed(),
        )
    }

    fun radio(body: String): RadioBatch {
        val root = parseMusicRoot(body) ?: return RadioBatch(emptyList(), null)
        val songs = LinkedHashMap<String, MusicSong>()
        root.collectEach("playlistPanelVideoRenderer") { panel ->
            panel.toRadioSongOrNull()?.let { songs.putIfAbsent(it.videoId, it) }
        }
        val next = root.firstObject("nextRadioContinuationData")?.str("continuation")
            ?: root.firstObject("nextContinuationData")?.str("continuation")
        return RadioBatch(songs.values.toList(), next, RadioChipParser.chips(root))
    }

    private fun JsonElement.playlistIdOfAlbum(): String? {
        var found: String? = null
        collectEach("watchEndpoint") { endpoint ->
            val id = endpoint.str("playlistId")
            if (found == null && id != null && id.startsWith(ALBUM_PLAYLIST_PREFIX)) found = id
        }
        if (found == null) {
            collectEach("watchPlaylistEndpoint") { endpoint ->
                val id = endpoint.str("playlistId")
                if (found == null && id != null && id.startsWith(ALBUM_PLAYLIST_PREFIX)) found = id
            }
        }
        return found
    }

    private fun JsonObject.seed(): RadioSeed? {
        var seed: RadioSeed? = null
        collectEach("watchEndpoint") { endpoint ->
            val playlist = endpoint.str("playlistId")
            if (seed == null && playlist != null) {
                seed = RadioSeed(endpoint.str("videoId"), playlist, endpoint.str("params"))
            }
        }
        if (seed == null) {
            collectEach("watchPlaylistEndpoint") { endpoint ->
                endpoint.str("playlistId")?.let { if (seed == null) seed = RadioSeed(null, it, endpoint.str("params")) }
            }
        }
        return seed
    }

    fun JsonObject.toArtistRef(browseId: String): MusicArtistRef? = MusicArtistRef(
        browseId = browseId,
        name = obj("title").text() ?: return null,
        subtitle = obj("subtitle").text(),
        thumbnailUrl = obj("thumbnailRenderer")?.bestThumbnailUrl(),
    )

    private fun JsonObject.toRadioSongOrNull(): MusicSong? {
        val videoId = str("videoId") ?: return null
        val watchUrl = FeedVideo.watchUrlFor(videoId) ?: return null
        val byline = obj("longBylineText").text().orEmpty().segments().filter { it.isCredit() }
        val links = obj("longBylineText").linkedRuns()
        return MusicSong(
            videoId = videoId,
            title = obj("title").text() ?: return null,
            artist = byline.firstOrNull() ?: obj("shortBylineText").text(),
            album = byline.drop(1).firstOrNull(),
            durationSeconds = obj("lengthText").text()?.takeIf { it.isClock() }
                ?.let(::parseClockToSeconds),
            thumbnailUrl = obj("thumbnail")?.bestThumbnailUrl(),
            watchUrl = watchUrl,
            artistId = links.idOf(ARTIST_ID_PREFIX),
            albumId = links.idOf(ALBUM_ID_PREFIX),
            artists = links.artistLinks(),
            origin = SongOrigin.of(
                obj("navigationEndpoint")?.firstObject("watchEndpointMusicConfig")?.str("musicVideoType"),
            ),
        )
    }

    private const val ROW = "musicResponsiveListItemRenderer"
    const val TWO_ROW = "musicTwoRowItemRenderer"
    private const val ALBUM_PREFIX = "MPREb_"
    private const val ALBUM_PLAYLIST_PREFIX = "OLAK5uy_"
}

/** An artist page's carousels: releases split into albums and singles, similar artists, and each shelf's See all. */
private class ArtistShelves(private val artist: String) {
    val albums = mutableListOf<MusicAlbumRef>()
    val singles = mutableListOf<MusicAlbumRef>()
    val similar = mutableListOf<MusicArtistRef>()
    var allAlbums: MusicListing? = null
        private set
    var allSingles: MusicListing? = null
        private set

    fun add(carousel: JsonObject) {
        val releases = mutableListOf<MusicAlbumRef>()
        carousel.collectEach(MusicPageParser.TWO_ROW) { item ->
            val link = item.obj("navigationEndpoint")?.firstBrowseLink() ?: return@collectEach
            when (link.pageType) {
                ALBUM_PAGE -> item.toAlbumRef(link.browseId, artist)?.let { releases += it }
                ARTIST_PAGE -> with(MusicPageParser) { item.toArtistRef(link.browseId) }?.let { similar += it }
                else -> Unit
            }
        }
        val (shelfAlbums, shelfSingles) = releases.partition { it.kind == MusicReleaseKind.ALBUM }
        albums += shelfAlbums
        singles += shelfSingles
        val more = carousel.seeAll() ?: return
        if (releases.isEmpty()) return
        if (shelfAlbums.size >= shelfSingles.size) allAlbums = allAlbums ?: more else allSingles = allSingles ?: more
    }

    private fun JsonObject.seeAll(): MusicListing? =
        obj("header")?.obj("musicCarouselShelfBasicHeaderRenderer")?.obj("moreContentButton")
            ?.firstBrowseLink()?.takeIf { it.pageType == DISCOGRAPHY_PAGE }?.let {
                MusicListing(
                    it.browseId,
                    it.params
                )
            }

    private companion object {
        const val DISCOGRAPHY_PAGE = "MUSIC_PAGE_TYPE_ARTIST_DISCOGRAPHY"
    }
}
