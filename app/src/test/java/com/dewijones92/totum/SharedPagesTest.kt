package com.dewijones92.totum

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.channel.ChannelRepository
import com.dewijones92.totum.data.channel.ChannelVideosResult
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.ui.common.MusicPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SharedPagesTest {

    private val asked = mutableListOf<String>()
    private val answers = mutableMapOf<String, CompletableDeferred<ChannelVideosResult>>()
    private val channels = object : ChannelRepository {
        override suspend fun fetchChannelVideos(channelUrl: HttpUrl): ChannelVideosResult {
            asked += channelUrl.value
            return answers.getOrPut(channelUrl.value) { CompletableDeferred() }.await()
        }
    }
    private val operations = Operations()
    private var followed = emptyList<MediaSource.VideoChannel>()
    private var locked = false

    private fun TestScope.pages() = SharedPages(channels, { followed }, operations, { locked }, backgroundScope)

    private fun SharedPages.share(text: String) = when (val link = sharedLinkIn(text)) {
        is SharedLink.Channel -> open(link, unnamed = "YouTube channel")
        is SharedLink.Playlist -> open(link)
        is SharedLink.Album, is SharedLink.Video -> openAlbum(link, unnamed = "Album")
        null -> error("not a link: $text")
    }

    private fun answer(url: String, result: ChannelVideosResult) {
        answers.getOrPut(url) { CompletableDeferred() }.complete(result)
    }

    private fun channel(url: String, title: String) = MediaSource.VideoChannel(SourceId(url), title, HttpUrl.of(url))

    @Test
    fun `a handle is looked up once, on the strip, and opens the channel it belongs to`() = runTest {
        val pages = pages()
        pages.share(HANDLE)
        runCurrent()

        val shown = operations.running.value.single()
        assertEquals(OperationKind.OPEN_PAGE, shown.kind)
        assertEquals("@somebody", shown.subject)
        assertNull("opened before it was known", pages.requested.value)

        answer(HANDLE, ChannelVideosResult.Success(ID, "Some Body", emptyList()))
        runCurrent()

        assertEquals(SharedPage.OfChannel(channel(BY_ID, "Some Body")), pages.requested.value)
        assertEquals(listOf(HANDLE), asked)
        assertTrue(operations.running.value.isEmpty())
    }

    @Test
    fun `a channel you follow opens at once and asks YouTube nothing`() = runTest {
        followed = listOf(channel(BY_ID, "Followed"))
        val pages = pages()

        pages.share(BY_ID)
        runCurrent()

        assertEquals(SharedPage.OfChannel(followed.single()), pages.requested.value)
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a look-up that fails still opens the page, which can try again`() = runTest {
        val pages = pages()
        pages.share(HANDLE)
        answer(HANDLE, ChannelVideosResult.Failure.Network("offline"))
        runCurrent()
        assertEquals(SharedPage.OfChannel(channel(HANDLE, "@somebody")), pages.requested.value)

        pages.consumed()
        pages.share(BY_ID)
        answer(BY_ID, ChannelVideosResult.Failure.NotAChannel("no uploads"))
        runCurrent()
        assertEquals(SharedPage.OfChannel(channel(BY_ID, "YouTube channel")), pages.requested.value)
    }

    @Test
    fun `a followed channel shared before the subscriptions loaded keeps its name when the look-up fails`() = runTest {
        val pages = pages()
        pages.share(BY_ID)
        runCurrent()
        assertEquals("the look-up did not start", listOf(BY_ID), asked)

        followed = listOf(channel(BY_ID, "Followed"))
        answer(BY_ID, ChannelVideosResult.Failure.Network("offline"))
        runCurrent()

        assertEquals(SharedPage.OfChannel(followed.single()), pages.requested.value)
    }

    @Test
    fun `cancelling the look-up from the strip opens nothing`() = runTest {
        val pages = pages()
        pages.share(HANDLE)
        runCurrent()

        operations.cancel(operations.running.value.single().id)
        answer(HANDLE, ChannelVideosResult.Success(ID, "Some Body", emptyList()))
        runCurrent()

        assertNull(pages.requested.value)
    }

    @Test
    fun `a second share takes over from a look-up still going`() = runTest {
        val pages = pages()
        pages.share(HANDLE)
        runCurrent()
        pages.share(PLAYLIST)
        val opened = pages.requested.value
        answer(HANDLE, ChannelVideosResult.Success(ID, "Some Body", emptyList()))
        runCurrent()

        assertEquals("the older link opened over the newer one", opened, pages.requested.value)
        assertEquals("VLPL6VJ2PQw8x0qsMx8GC1cga3zN7k9AVyAE", (opened as SharedPage.OfPlaylist).playlist.browseId)
    }

    @Test
    fun `the same playlist shared twice is asked for twice`() = runTest {
        val pages = pages()
        pages.share(PLAYLIST)
        val first = pages.requested.value
        pages.consumed()
        pages.share(PLAYLIST)

        assertEquals(first, pages.requested.value)
    }

    @Test
    fun `an album opens its page each time, alone or beside a song, and a song alone opens none`() = runTest {
        val pages = pages()
        val page = SharedPage.OfAlbum(MusicPage.Album(browseId = null, playlistId = ALBUM, title = "Album"))
        pages.share(SONG)
        assertNull(pages.requested.value)

        pages.share("https://music.youtube.com/playlist?list=$ALBUM")
        assertEquals(page, pages.requested.value)
        pages.consumed()
        pages.share("$SONG&list=$ALBUM")
        assertEquals(page, pages.requested.value)
    }

    @Test
    fun `a phone locked for a child opens no page, even one locked during the look-up`() = runTest {
        val pages = pages()
        locked = true
        pages.share(PLAYLIST)
        pages.share("https://music.youtube.com/playlist?list=$ALBUM")
        pages.share(HANDLE)
        runCurrent()
        assertNull(pages.requested.value)
        assertTrue(asked.isEmpty())

        locked = false
        pages.share(HANDLE)
        runCurrent()
        locked = true
        answer(HANDLE, ChannelVideosResult.Success(ID, "Some Body", emptyList()))
        runCurrent()
        assertNull("it opened over the lock", pages.requested.value)
    }

    private companion object {
        const val ID = "UCaaaaaaaaaaaaaaaaaaaaaa"
        const val BY_ID = "https://www.youtube.com/channel/$ID"
        const val HANDLE = "https://www.youtube.com/@somebody"
        const val ALBUM = "OLAK5uy_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
        const val SONG = "https://music.youtube.com/watch?v=aaaaaaaaaaa"
        const val PLAYLIST = "https://www.youtube.com/playlist?list=PL6VJ2PQw8x0qsMx8GC1cga3zN7k9AVyAE"
    }
}
