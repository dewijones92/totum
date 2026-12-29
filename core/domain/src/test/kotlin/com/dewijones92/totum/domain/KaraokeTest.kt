package com.dewijones92.totum.domain

import com.dewijones92.totum.common.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeTest {

    private val song = requireNotNull(KaraokeSongId.parse("tin-boat"))

    private fun item(id: String, mediaUrl: String? = null) = MediaItem(
        id = MediaItemId(id),
        sourceId = KaraokeIds.SOURCE,
        title = "Tin boat",
        publishedAt = null,
        duration = null,
        mediaUrl = mediaUrl?.let(HttpUrl::of),
        thumbnailUrl = HttpUrl.of("https://songs.example/r7/tin-boat.jpg"),
        contentKind = MediaContentKind.MUSIC,
    )

    private val playable = requireNotNull(item("karaoke:tin-boat").toPlayableOrNull())

    @Test
    fun `a song is written down as its id and read back`() {
        val (type, handle) = playable.handle.persisted()

        assertEquals("KARAOKE" to "song=tin-boat", type to handle)
        assertEquals(PlayHandle.Karaoke(song), playHandleFrom(type, handle))
        assertNull(playHandleFrom(type, "song=../etc"))
        assertNull(playHandleFrom(type, null))
        assertFalse(persistedCanBeFetched(type, hasMediaUrl = true))
    }

    @Test
    fun `a version that does not know karaoke finds nothing to play, not a file called after the song`() {
        val asOldAppsRead = playHandleFrom("A WORD OF LATER", "song=tin-boat")

        assertEquals(PlayHandle.Podcast(), asOldAppsRead)
    }

    @Test
    fun `what the player held is kept without the address it played from`() {
        val kept = requireNotNull(item("karaoke:tin-boat", "https://songs.example/r7/a.mp4").karaokeOrNull())

        assertNull(kept.item.mediaUrl)
        assertEquals(song, KaraokeIds.parsePicture(requireNotNull(kept.item.thumbnailUrl).value))
        assertFalse("songs.example" in kept.toString())
        assertNull(item("another").karaokeOrNull())
    }

    @Test
    fun `it is told by a neutral name, and anything else by its own`() {
        assertEquals(KaraokeIds.UNNAMED, item("karaoke:tin-boat").toldTitle)
        assertEquals("Tin boat", item("another").toldTitle)
        assertEquals(KaraokeIds.UNNAMED, KaraokeIds.toldName("karaoke:an id of a later version", "Tin boat"))
    }

    @Test
    fun `it streams as a film, or as sound when only sound is wanted, and not offline`() {
        assertEquals(PlayRoute.KaraokeStream(playable, song, soundOnly = false), routed())
        assertEquals(PlayRoute.KaraokeStream(playable, song, soundOnly = true), routed(audio = true))
        assertEquals(PlayRoute.Refused(Refusal.NotOnThisDevice), routed(offline = true))
        assertEquals(PlayedFrom.STREAM, routed().playedFrom())
    }

    private fun routed(offline: Boolean = false, audio: Boolean = false) =
        playable.routeNow(onDisk = null, offline = offline, audioPreferred = audio)

    @Test
    fun `it has a picture, can be started, is not saved, and is shared by its title alone`() {
        assertEquals(Picture.YES, playable.picture)
        assertEquals(Picture.YES, playable.item.picture)
        assertTrue(playable.item.canStart)
        assertFalse(playable.item.canBeDownloaded)
        assertNull(playable.fetchUrl)
        assertEquals(MediaKind.PODCAST, playable.pillar)
        assertEquals("Karaoke", playable.handle.label)
        assertTrue(item("karaoke:tin-boat", "https://songs.example/a.mp4").shareLink(null) is ShareLink.TitleOnly)
        assertTrue(FollowedSources.nothingToFollow(playable.item).orEmpty().startsWith("karaoke"))
    }

    @Test
    fun `only a well-made id is a song`() {
        listOf("", "Tin", "../x", "a/b", "a b", "7up").forEach { assertNull(it, KaraokeSongId.parse(it)) }
        assertNull(KaraokeIds.parse(MediaItemId("tin-boat")))
        assertNull(KaraokeIds.parsePicture("https://songs.example/tin-boat"))
    }
}
