package com.dewijones92.totum.ui.search

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.data.search.SearchHit
import com.dewijones92.totum.data.search.SearchSection
import com.dewijones92.totum.data.torrent.TorrentLink
import com.dewijones92.totum.innertube.music.MusicAlbumRef
import com.dewijones92.totum.innertube.music.MusicArtistRef
import com.dewijones92.totum.innertube.music.MusicReleaseKind
import com.dewijones92.totum.ui.search.SearchViewModel.Results
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTabsTest {

    private val nothingYet = Results.Loaded(
        podcasts = SearchSection.Searching,
        videos = SearchSection.Searching,
        torrents = SearchSection.Absent,
    )

    private fun videos(count: Int, more: Boolean = false) = SearchSection.Found(
        Page(
            (1..count).map {
                SearchHit.Video("video $it", null, null, HttpUrl.of("https://www.youtube.com/watch?v=v$it"), null)
            },
            PageToken("next").takeIf { more },
        ),
    )

    private fun torrents(count: Int, waitingFor: List<String> = emptyList()) = SearchSection.Found(
        (1..count).map {
            SearchHit.Torrent("torrent $it", null, null, TorrentLink.Magnet("magnet:?xt=urn:btih:$it"), 1, 1, null)
        },
        waitingFor,
    )

    private val oneAlbum = SearchSection.Found(
        Page.last(listOf(SearchHit.Album(MusicAlbumRef("MPREb_1", "Album", null, null, MusicReleaseKind.ALBUM, null)))),
    )

    private val oneArtistOfMore = SearchSection.Found(
        Page(listOf(SearchHit.Artist(MusicArtistRef("UC1", "Artist", null, null))), PageToken("next")),
    )

    private fun tabs(results: Results.Loaded) = searchTabsFor(results, "a query")

    private fun tab(results: Results.Loaded, tab: SearchTab) = tabs(results).single { it.tab == tab }

    @Test
    fun `a section this phone does not have gets no tab, and one still out does`() {
        assertEquals(
            listOf(SearchTab.VIDEOS, SearchTab.PODCASTS, SearchTab.SONGS),
            tabs(nothingYet).map { it.tab },
        )
        assertTrue(tabs(nothingYet).all { it.searching && countText(it) == null })
    }

    @Test
    fun `a count reads as partial while more can be fetched or an indexer is still out`() {
        val some = nothingYet.copy(videos = videos(3, more = true), torrents = torrents(2, listOf("an indexer")))

        assertEquals("3+", countText(tab(some, SearchTab.VIDEOS)))
        assertFalse("another page is not a search in progress", tab(some, SearchTab.VIDEOS).searching)
        assertEquals("2+", countText(tab(some, SearchTab.TORRENTS)))
        assertTrue(tab(some, SearchTab.TORRENTS).searching)

        val all = nothingYet.copy(videos = videos(3), torrents = torrents(2))
        assertEquals("3", countText(tab(all, SearchTab.VIDEOS)))
        assertEquals("2", countText(tab(all, SearchTab.TORRENTS)))
    }

    @Test
    fun `an answer of nothing is empty, and a failure is not`() {
        val results = nothingYet.copy(videos = videos(0), torrents = SearchSection.Failed("the Pi is not there"))

        assertTrue(tab(results, SearchTab.VIDEOS).empty)
        assertEquals("0", countText(tab(results, SearchTab.VIDEOS)))
        assertTrue(tab(results, SearchTab.TORRENTS).failed)
        assertFalse(tab(results, SearchTab.TORRENTS).empty)
    }

    @Test
    fun `albums and artists share a tab that counts both and fails only when both do`() {
        val both = tab(nothingYet.copy(albums = oneAlbum, artists = oneArtistOfMore), SearchTab.ALBUMS_AND_ARTISTS)
        assertEquals("2+", countText(both))

        val failed = SearchSection.Failed("no answer")
        val half = tab(nothingYet.copy(albums = oneAlbum, artists = failed), SearchTab.ALBUMS_AND_ARTISTS)
        assertEquals("1", countText(half))
        assertFalse(half.failed)
        assertTrue(tab(nothingYet.copy(albums = failed, artists = failed), SearchTab.ALBUMS_AND_ARTISTS).failed)
    }

    @Test
    fun `the tab shown first is the first with something in it`() {
        val slowVideos = nothingYet.copy(torrents = torrents(1))
        assertEquals(SearchTab.TORRENTS, defaultSearchTab(tabs(slowVideos)))
        assertEquals(SearchTab.VIDEOS, defaultSearchTab(tabs(slowVideos.copy(videos = videos(1)))))
    }

    @Test
    fun `with nothing found yet it is the first still out or failed, then the first of all, then none`() {
        val videosEmpty = nothingYet.copy(videos = videos(0), podcasts = SearchSection.Failed("no answer"))
        assertEquals(SearchTab.PODCASTS, defaultSearchTab(tabs(videosEmpty)))

        val allEmpty = nothingYet.copy(
            videos = videos(0),
            podcasts = SearchSection.Found(emptyList()),
            songs = SearchSection.Absent,
        )
        assertEquals(SearchTab.VIDEOS, defaultSearchTab(tabs(allEmpty)))
        assertEquals(null, defaultSearchTab(emptyList()))
    }
}
