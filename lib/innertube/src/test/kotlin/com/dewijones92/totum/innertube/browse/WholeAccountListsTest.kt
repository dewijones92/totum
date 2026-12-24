package com.dewijones92.totum.innertube.browse

import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import com.dewijones92.totum.innertube.music.HttpYouTubeMusicLibrary
import com.dewijones92.totum.innertube.music.LibraryResult
import com.dewijones92.totum.innertube.playlists.HttpYouTubePlaylists
import com.dewijones92.totum.innertube.playlists.PlaylistsResult
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WholeAccountListsTest {

    private val server = MockWebServer()

    @Before fun setUp() = server.start()

    @After fun tearDown() = server.close()

    private val account =
        YouTubeAccount(FakeYouTubeAuth(), InMemoryTokenStore(TOKENS), nowEpochSeconds = { 0 })

    private fun innerTube() = InnerTubeClient(OkHttpClient(), browseUrl = server.url("/browse").toString())

    private fun library() = HttpYouTubeMusicLibrary(account, innerTube())

    private fun playlists() = HttpYouTubePlaylists(account, innerTube())

    @Test
    fun `playlists on the second page are read too`() = runBlocking {
        page(playlist("VLone"), next = "page2")
        page(playlist("VLtwo"))

        val read = playlists().myPlaylists() as PlaylistsResult.Success

        assertEquals(listOf("VLone", "VLtwo"), read.playlists.map { it.browseId })
        assertTrue(read.complete)
        server.takeRequest()
        val second = server.takeRequest().body!!.utf8()
        assertTrue(second, "\"continuation\":\"page2\"" in second)
    }

    @Test
    fun `saved albums, playlists and artists on the second page are read too`() = runBlocking {
        page(album("MPREb_one"), next = "page2")
        page(album("MPREb_two"))
        page(playlist("VLone"), next = "page2")
        page(playlist("VLtwo"))
        page(artist("One"), next = "page2")
        page(artist("Two"))

        val albums = library().albums() as LibraryResult.Success
        val playlists = library().playlists() as LibraryResult.Success
        val artists = library().artists() as LibraryResult.Success

        assertEquals(listOf("MPREb_one", "MPREb_two"), albums.value.map { it.browseId })
        assertEquals(listOf("VLone", "VLtwo"), playlists.value.map { it.browseId })
        assertEquals(listOf("One", "Two"), artists.value.map { it.name })
        assertTrue(albums.complete && playlists.complete && artists.complete)
    }

    @Test
    fun `a list that never ends stops at the limit`() = runBlocking {
        repeat(LIMIT + 1) { page(playlist("VL$it"), next = "page$it") }

        val read = playlists().myPlaylists() as PlaylistsResult.Success

        assertEquals(LIMIT, read.playlists.size)
        assertFalse(read.complete)
        assertEquals(LIMIT, server.requestCount)
    }

    @Test
    fun `a later page that fails keeps the ones that worked, and the list is partial`() = runBlocking {
        page(playlist("VLone"), next = "page2")
        server.enqueue(MockResponse.Builder().code(500).body("").build())

        val read = playlists().myPlaylists() as PlaylistsResult.Success

        assertEquals(listOf("VLone"), read.playlists.map { it.browseId })
        assertFalse(read.complete)
    }

    @Test
    fun `a later page we can make nothing of leaves the list partial, not complete`() = runBlocking {
        page(album("MPREb_one"), next = "page2")
        page("""{"someNewRenderer":{"title":"An album in a shape we do not know"}}""")

        val albums = library().albums() as LibraryResult.Success

        assertEquals(listOf("MPREb_one"), albums.value.map { it.browseId })
        assertFalse(albums.complete)
    }

    @Test
    fun `an account with none of them is a whole, empty list`() = runBlocking {
        page("""{"messageRenderer":{}}""")

        assertEquals(LibraryResult.Success(emptyList<Any>()), library().albums())
    }

    @Test
    fun `what was played lately is one page, however many there are`() = runBlocking {
        page(album("MPREb_one"), next = "page2")

        val recent = library().recentAlbums() as LibraryResult.Success

        assertEquals(listOf("MPREb_one"), recent.value.map { it.browseId })
        assertEquals(1, server.requestCount)
    }

    private fun page(tile: String, next: String? = null) {
        val more = next?.let {
            ""","continuations":[{"nextContinuationData":{"continuation":"$it"}}]"""
        }.orEmpty()
        val body = """{"contents":{"gridRenderer":{"items":[$tile]$more}}}"""
        server.enqueue(MockResponse.Builder().code(200).body(body).build())
    }

    private fun playlist(id: String) =
        """{"tileRenderer":{"contentType":"TILE_CONTENT_TYPE_PLAYLIST",""" +
            """"onSelectCommand":{"browseEndpoint":{"browseId":"$id"}},""" +
            """"metadata":{"tileMetadataRenderer":{"title":{"simpleText":"A playlist"}}}}}"""

    private fun album(id: String) =
        """{"tileRenderer":{"metadata":{"tileMetadataRenderer":{"title":{"runs":[{"text":"An album",""" +
            """"navigationEndpoint":{"browseEndpoint":{"browseId":"$id",""" +
            """"browseEndpointContextSupportedConfigs":{"browseEndpointContextMusicConfig":""" +
            """{"pageType":"MUSIC_PAGE_TYPE_ALBUM"}}}}}]}}}}}"""

    private fun artist(name: String) =
        """{"tileRenderer":{"contentType":"TILE_CONTENT_TYPE_CHANNEL",""" +
            """"metadata":{"tileMetadataRenderer":{"title":{"simpleText":"$name"}}}}}"""

    private companion object {
        const val LIMIT = 20
        val TOKENS = OAuthTokens(AccessToken("at"), RefreshToken("rt"), expiresAtEpochSeconds = 3_600)
    }
}
