package com.dewijones92.totum

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Whether a shared link plays, and as which video.
 *
 * Both halves have cost a real report. A share that plays TWICE is worse than one that never
 * plays — it interrupts something you chose — and a share whose URL is not canonicalised becomes a
 * different video from the identical one already in your queue.
 */
class SharedLinkTest {

    private val watch = "https://www.youtube.com/watch?v=GGY17VD_9Bs"

    @Test
    fun `a shared watch link plays`() {
        assertEquals(watch, sharedWatchUrl(watch)?.value)
    }

    /** Share sheets send a sentence, not a bare URL. */
    @Test
    fun `a link inside a sentence is found`() {
        val text = "Check this out $watch pretty good"

        assertEquals(watch, sharedWatchUrl(text)?.value)
    }

    @Test
    fun `a share delivered just now is fresh`() {
        assertEquals(ShareArrival.FRESH, shareArrival(launchedFromHistory = false, restored = false))
    }

    /**
     * Report 0.1.514: the app cold-started from Recents and 48ms later replayed a share from an
     * earlier session, putting it over the news. The intent Recents replays is the task's own copy,
     * so no mark this process put on it can be there.
     */
    @Test
    fun `a share reopened from Recents is a replay`() {
        assertEquals(
            ShareArrival.REOPENED_FROM_RECENTS,
            shareArrival(launchedFromHistory = true, restored = false),
        )
    }

    /**
     * Report 0.1.346: one link fired five times over five hours. An activity rebuilt from saved
     * state gets back the intent it was first started with, whichever process rebuilds it.
     */
    @Test
    fun `a share on a restored activity is a replay`() {
        assertEquals(ShareArrival.RESTORED, shareArrival(launchedFromHistory = false, restored = true))
        assertEquals(
            ShareArrival.REOPENED_FROM_RECENTS,
            shareArrival(launchedFromHistory = true, restored = true),
        )
    }

    /**
     * The share sheet's tracking parameter must not survive: the URL is the video's identity
     * everywhere, so `?si=` would make this a different video from the same one already queued.
     */
    @Test
    fun `a share sheet's tracking parameter is stripped`() {
        val shared = "https://youtu.be/GGY17VD_9Bs?si=aBcDeFgH"

        val url = sharedWatchUrl(shared)?.value

        assertEquals(false, url?.contains("si="))
    }

    /** A share whose id is not the first parameter used to be thrown away before any resolve. */
    @Test
    fun `a link with the id after another parameter plays`() {
        assertEquals(watch, sharedWatchUrl("https://m.youtube.com/watch?feature=shared&v=GGY17VD_9Bs")?.value)
    }

    @Test
    fun `a shorts link is a watch link`() {
        assertEquals(
            true,
            sharedWatchUrl("https://www.youtube.com/shorts/GGY17VD_9Bs") != null,
        )
    }

    @Test
    fun `a shorts link is still a short once it is a watch address`() {
        val link = sharedLinkIn("look https://www.youtube.com/shorts/GGY17VD_9Bs?si=Ab12") as SharedLink.Video
        assertEquals(watch, link.url.value)

        val item = requireNotNull(placeholderFor(link.url, SourceId("shared")))
        assertEquals(MediaContentKind.SHORT, item.sharedAsAShort(link).contentKind)
        val other = sharedLinkIn(watch) as SharedLink.Video
        assertEquals(MediaContentKind.STANDARD, item.sharedAsAShort(other).contentKind)
    }

    @Test
    fun `a link that is not YouTube is ignored`() {
        assertNull(sharedWatchUrl("https://example.com/watch?v=abc"))
    }

    @Test
    fun `text with no link at all is ignored`() {
        assertNull(sharedWatchUrl("no link here"))
        assertNull(sharedWatchUrl(null))
    }

    /**
     * A link that cannot be resolved right now is queued by its id, not lost. Report 0.1.477: shared
     * with no network, 53s of retries, gone. The entry needs only the watch URL — the queue
     * re-resolves from it when it plays — so the title is the id until then.
     */
    @Test
    fun `an unresolvable share still becomes a queue entry by its id`() {
        val item = placeholderFor(HttpUrl.of(watch), SourceId("shared"))

        assertEquals("GGY17VD_9Bs", item?.id?.value)
        assertEquals(watch, item?.mediaUrl?.value)
        assertEquals("YouTube video GGY17VD_9Bs", item?.title)
        assertEquals("https://i.ytimg.com/vi/GGY17VD_9Bs/hqdefault.jpg", item?.thumbnailUrl?.value)
    }

    /** And a URL that is not a video has nothing to queue — better nothing than a broken row. */
    @Test
    fun `a non-video link is not queued`() {
        assertNull(placeholderFor(HttpUrl.of("https://www.youtube.com/@NorvaleMedia"), SourceId("shared")))
    }

    @Test
    fun `a song shared from an album names the album's playlist too`() {
        val shared = "https://m.youtube.com/watch?v=RHlqxABCDEF&list=OLAK5uy_nMJmELuIq7hkr1fvMVh2JK50kfaoKr5yw&index=12"

        assertEquals("OLAK5uy_nMJmELuIq7hkr1fvMVh2JK50kfaoKr5yw", sharedAlbumPlaylistId(shared))
    }

    @Test
    fun `an album link with no song is still an album`() {
        val shared = "Listen on YouTube Music " +
            "https://music.youtube.com/playlist?list=OLAK5uy_l4Z8njnOK_Q-MOVqKoq9tU98JqO20Mvnw&si=x"

        assertEquals("OLAK5uy_l4Z8njnOK_Q-MOVqKoq9tU98JqO20Mvnw", sharedAlbumPlaylistId(shared))
    }

    @Test
    fun `an ordinary playlist or a plain video is not an album`() {
        assertNull(
            sharedAlbumPlaylistId("https://www.youtube.com/watch?v=RHlqxABCDEF&list=PL6VJ2PQw8x0qsMx8GC1cga3zN7k9AVyAE")
        )
        assertNull(sharedAlbumPlaylistId("https://youtu.be/RHlqxABCDEF"))
        assertNull(sharedAlbumPlaylistId(null))
    }

    @Test
    fun `a live or premiere recording link plays`() {
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            sharedWatchUrl("Watch live https://www.youtube.com/live/dQw4w9WgXcQ?si=Ab12")?.value,
        )
    }

    @Test
    fun `the video link is found even when another link comes first`() {
        val text = "via https://example.com/blog and the video https://youtu.be/dQw4w9WgXcQ?t=42"

        assertEquals("https://www.youtube.com/watch?v=dQw4w9WgXcQ", sharedWatchUrl(text)?.value)
    }

    @Test
    fun `why a share was not played is said in words`() {
        assertEquals("no link in the shared text", whyNotPlayable(null))
        assertEquals("no link in the shared text", whyNotPlayable("just some words"))
        assertEquals(
            "1 link(s), none of a kind Totum opens: example.com",
            whyNotPlayable("see https://example.com/blog?x=1")
        )
    }

    @Test
    fun `a share is described by its type, whether it had a stream, and the length of its text, never the text`() {
        assertEquals(
            "SEND mime=text/plain stream=false textLength=11",
            describeShare("android.intent.action.SEND", "text/plain", hasStream = false, text = "secret word"),
        )
        assertEquals(
            "SEND mime=image/png stream=true textLength=0",
            describeShare("android.intent.action.SEND", "image/png", hasStream = true, text = null),
        )
        assertEquals(
            "VIEW mime=none stream=false textLength=0",
            describeShare("android.intent.action.VIEW", null, hasStream = false, text = ""),
        )
        assertFalse(
            describeShare("android.intent.action.SEND", "text/plain", hasStream = false, text = "secret word")
                .contains("secret")
        )
    }

    @Test
    fun `a share with no link at all says so`() {
        for (text in listOf(null, "", "just some words")) {
            assertEquals(R.string.share_no_link, unplayableShareNotice("android.intent.action.SEND", text))
        }
    }

    @Test
    fun `a link Totum cannot open says so, whether it was shared or opened`() {
        val links = listOf(
            "https://www.youtube.com/",
            "https://www.youtube.com/feed/subscriptions",
            "https://www.youtube.com/channel/notAChannelId",
            "https://www.youtube.com/playlist?list=RDdQw4w9WgXcQ",
            "https://example.com/@NorvaleMedia",
            "https://notyoutube.com/@NorvaleMedia",
            "see https://example.com/blog",
        )
        for (action in listOf("android.intent.action.SEND", "android.intent.action.VIEW")) {
            for (link in links) {
                assertNull(link, sharedLinkIn(link))
                assertEquals(link, R.string.share_link_not_opened, unplayableShareNotice(action, link))
            }
        }
    }

    @Test
    fun `an app opened with no link, which is not a share, has nothing to say`() {
        assertNull(unplayableShareNotice("android.intent.action.VIEW", null))
        assertNull(unplayableShareNotice(null, null))
    }

    @Test
    fun `a channel link names the channel, by its id, its handle or its old address`() {
        val id = "UCaaaaaaaaaaaaaaaaaaaaaa"
        val byId = HttpUrl.of("https://www.youtube.com/channel/$id")
        val expected = mapOf(
            "https://www.youtube.com/channel/$id" to SharedLink.Channel(byId, id, name = null),
            "https://m.youtube.com/channel/$id/videos?si=abc" to SharedLink.Channel(byId, id, name = null),
            "https://www.youtube.com/@NorvaleMedia" to byName("@NorvaleMedia", "@NorvaleMedia"),
            "https://youtube.com/@NorvaleMedia?si=Ab12" to byName("@NorvaleMedia", "@NorvaleMedia"),
            "https://www.youtube.com/@NorvaleMedia/playlists" to byName("@NorvaleMedia", "@NorvaleMedia"),
            "Look at https://www.youtube.com/@NorvaleMedia." to byName("@NorvaleMedia", "@NorvaleMedia"),
            "https://www.youtube.com/@caf%C3%A9" to byName("@caf%C3%A9", "@café"),
            "https://www.youtube.com/c/NorvaleMedia" to byName("c/NorvaleMedia", "NorvaleMedia"),
            "https://www.youtube.com/user/NorvaleMedia/featured" to byName("user/NorvaleMedia", "NorvaleMedia"),
        )

        expected.forEach { (text, link) -> assertEquals(text, link, sharedLinkIn(text)) }
    }

    private fun byName(path: String, name: String) =
        SharedLink.Channel(HttpUrl.of("https://www.youtube.com/$path"), id = null, name = name)

    @Test
    fun `an ordinary playlist link names the playlist, and one from YouTube Music says it is music`() {
        val id = "PL6VJ2PQw8x0qsMx8GC1cga3zN7k9AVyAE"

        assertEquals(
            SharedLink.Playlist(id, music = false),
            sharedLinkIn("A list https://www.youtube.com/playlist?list=$id&si=Ab12"),
        )
        assertEquals(
            SharedLink.Playlist(id, music = true),
            sharedLinkIn("https://music.youtube.com/playlist?si=Ab12&list=$id"),
        )
    }

    @Test
    fun `YouTube Music's own Liked Music list is a playlist too`() {
        assertEquals(
            SharedLink.Playlist("LM", music = true),
            sharedLinkIn("https://music.youtube.com/playlist?list=LM&si=Ab12"),
        )
    }

    @Test
    fun `a video link that also names a playlist is a video, and nothing else opens`() {
        val shared = "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL6VJ2PQw8x0qsMx8GC1cga3zN7k9AVyAE&index=3"

        assertEquals(
            SharedLink.Video(HttpUrl.of("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), albumPlaylistId = null),
            sharedLinkIn(shared),
        )
    }

    @Test
    fun `a video wins over a channel named before it in the same text`() {
        val text = "from https://www.youtube.com/@NorvaleMedia watch https://youtu.be/dQw4w9WgXcQ"

        assertEquals(
            SharedLink.Video(HttpUrl.of("https://www.youtube.com/watch?v=dQw4w9WgXcQ"), albumPlaylistId = null),
            sharedLinkIn(text),
        )
    }

    @Test
    fun `an album link is still an album, with its song when it names one`() {
        val album = "OLAK5uy_nMJmELuIq7hkr1fvMVh2JK50kfaoKr5yw"

        assertEquals(SharedLink.Album(album), sharedLinkIn("https://music.youtube.com/playlist?list=$album"))
        assertEquals(
            SharedLink.Video(HttpUrl.of("https://www.youtube.com/watch?v=RHlqxABCDEF"), albumPlaylistId = album),
            sharedLinkIn("https://m.youtube.com/watch?v=RHlqxABCDEF&list=$album"),
        )
    }
}
