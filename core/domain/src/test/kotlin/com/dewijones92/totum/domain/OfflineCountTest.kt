package com.dewijones92.totum.domain

import com.dewijones92.totum.common.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineCountTest {

    private val ids = listOf("a", "b", "c", "d").map(::MediaItemId)

    @Test
    fun `counts finished and running downloads among the items, ignoring everything else`() {
        val states = mapOf(
            MediaItemId("a") to DownloadState.Downloaded("/a", audioOnly = true),
            MediaItemId("b") to DownloadState.Downloading(10, 100),
            MediaItemId("z") to DownloadState.Downloaded("/z"),
        )

        val count = offlineCount(ids, states)

        assertEquals(OfflineCount(total = 4, downloaded = 1, inProgress = 1), count)
        assertFalse(count.complete)
    }

    @Test
    fun `everything downloaded is complete`() {
        val states = ids.associateWith { DownloadState.Downloaded("/${it.value}") }

        assertTrue(offlineCount(ids, states).complete)
    }

    @Test
    fun `nothing at all is not complete`() {
        assertFalse(offlineCount(emptyList(), emptyMap()).complete)
    }

    @Test
    fun `an item listed twice counts once`() {
        val count = offlineCount(ids + ids.first(), emptyMap())

        assertEquals(4, count.total)
        assertEquals(4, count.missing)
    }

    @Test
    fun `a file that lives on the phone is on it without any download`() {
        val file = PhoneMediaIds.id(PhoneMediaKind.AUDIO, PhoneMediaIds.keyOf("7", "/music/a.mp3"))

        val count = offlineCount(listOf(file, MediaItemId("a")), emptyMap())

        assertEquals(OfflineCount(total = 2, downloaded = 1, inProgress = 0), count)
        assertEquals(1, count.missing)
    }

    @Test
    fun `a failed download is still missing`() {
        val states = mapOf(MediaItemId("a") to DownloadState.Failed("timed out"))

        assertEquals(OfflineStanding.MISSING, offlineStanding(MediaItemId("a"), states[MediaItemId("a")]))
        assertEquals(4, offlineCount(ids, states).missing)
    }

    @Test
    fun `what can never be fetched is not missing, and does not hold up the rest being complete`() {
        val members = listOf(CollectionMember(MediaItemId("a")), CollectionMember(MediaItemId("tv"), fetchable = false))

        val before = offlineCountOf(members, emptyMap())
        val after = offlineCountOf(members, mapOf(MediaItemId("a") to DownloadState.Downloaded("/a")))

        assertEquals(OfflineCount(total = 2, downloaded = 0, inProgress = 0, cannot = 1), before)
        assertEquals(1, before.missing)
        assertTrue(after.complete)
    }

    @Test
    fun `a list nothing in it can be fetched is not complete`() {
        val members = listOf(CollectionMember(MediaItemId("tv"), fetchable = false))

        assertFalse(offlineCountOf(members, emptyMap()).complete)
    }

    @Test
    fun `a programme that only plays elsewhere cannot be fetched, a song and an episode can`() {
        val watch = HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")
        val video =
            MediaItem(MediaItemId("v"), SourceId("s"), "v", publishedAt = null, duration = null, mediaUrl = watch)

        assertTrue(PlayableItem(video, PlayHandle.Video(watch)).asMember.fetchable)
        assertTrue(PlayableItem(video, PlayHandle.Podcast()).asMember.fetchable)
        assertFalse(PlayableItem(video, PlayHandle.External(watch)).asMember.fetchable)
        assertTrue(persistedCanBeFetched(PlayHandle.Video(watch).persisted().first, hasMediaUrl = false))
        assertTrue(persistedCanBeFetched(PlayHandle.Podcast().persisted().first, hasMediaUrl = true))
        assertFalse(persistedCanBeFetched(PlayHandle.Podcast().persisted().first, hasMediaUrl = false))
        assertFalse(persistedCanBeFetched(PlayHandle.External(watch).persisted().first, hasMediaUrl = true))
    }
}
