package com.dewijones92.totum.innertube.music

import com.dewijones92.totum.innertube.auth.AccessTokenResult
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.browse.BrowseTarget
import com.dewijones92.totum.innertube.browse.EveryPage
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.browse.InnerTubeResponse
import com.dewijones92.totum.innertube.browse.WholeList
import com.dewijones92.totum.innertube.browse.parsed
import com.dewijones92.totum.innertube.playlists.Playlist
import com.dewijones92.totum.innertube.playlists.PlaylistsResponseParser

public class HttpYouTubeMusicLibrary(
    private val account: YouTubeAccount,
    private val innerTube: InnerTubeClient,
) : YouTubeMusicLibrary {

    private val everyPage = EveryPage(account, innerTube, tag = "music", maxPages = MAX_PAGES)

    override suspend fun albums(): LibraryResult<List<MusicAlbumRef>> =
        everyPage.of(ALBUMS, MusicAlbumRef::browseId, MusicLibraryParser::albumsPage).asLibrary()

    override suspend fun recentAlbums(): LibraryResult<List<MusicAlbumRef>> =
        browse(RECENT) { MusicLibraryParser.libraryAlbums(it) }

    override suspend fun playlists(): LibraryResult<List<Playlist>> =
        everyPage.of(PLAYLISTS, Playlist::browseId, PlaylistsResponseParser::parsePage).asLibrary()

    override suspend fun artists(): LibraryResult<List<LibraryArtist>> =
        everyPage.of(ARTISTS, LibraryArtist::name, MusicLibraryParser::artistsPage).asLibrary()

    override suspend fun likedSongCount(): LibraryResult<Int?> =
        browse(YouTubeMusicLibrary.LIKED_MUSIC_BROWSE_ID) { MusicLibraryParser.songCount(it) }

    private fun <T> WholeList<T>.asLibrary(): LibraryResult<List<T>> = when (this) {
        is WholeList.Read -> LibraryResult.Success(items, complete)
        WholeList.SignedOut -> LibraryResult.SignedOut
        is WholeList.Failure -> LibraryResult.Failure(detail)
    }

    private suspend fun <T> browse(browseId: String, read: (String) -> T): LibraryResult<T> {
        val token = when (val result = account.accessToken()) {
            is AccessTokenResult.Available -> result.token
            AccessTokenResult.SignedOut -> return LibraryResult.SignedOut
            is AccessTokenResult.Failure -> return LibraryResult.Failure(result.detail)
        }
        return when (val browsed = innerTube.browse(BrowseTarget.Id(browseId), token)) {
            is InnerTubeResponse.Success -> LibraryResult.Success(browsed.parsed(read))
            InnerTubeResponse.Unauthorized -> LibraryResult.SignedOut
            is InnerTubeResponse.Failure -> LibraryResult.Failure(browsed.detail)
        }
    }

    private companion object {
        const val MAX_PAGES = 20
        const val ALBUMS = "FEmusic_liked_albums"
        const val RECENT = "FEmusic_last_played"
        const val PLAYLISTS = "FEmusic_liked_playlists"
        const val ARTISTS = "FEmusic_library_corpus_artists"
    }
}
