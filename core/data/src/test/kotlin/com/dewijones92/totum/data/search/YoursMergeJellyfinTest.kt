package com.dewijones92.totum.data.search

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.jellyfin.JellyfinItem
import com.dewijones92.totum.data.jellyfin.JellyfinKind
import com.dewijones92.totum.data.jellyfin.toPlayable
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.isJellyfin
import com.dewijones92.totum.domain.picture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YoursMergeJellyfinTest {

    private val heat = JellyfinItem(
        id = "94effbb4000000000000000000000001",
        name = "Heat",
        kind = JellyfinKind.MOVIE,
        year = 1995,
        runtimeMs = 170 * 60_000L,
        overview = "A crew of thieves and the detective who hunts them.",
        container = "mkv",
    )

    private val fresh = heat.toPlayable(
        HttpUrl.of("https://totum.example/fetch/jellyfin/stream/${heat.id}.mkv"),
        HttpUrl.of("https://totum.example/fetch/jellyfin/image/${heat.id}"),
    )

    private val staleCopy = PlayableItem(
        MediaItem(
            id = fresh.item.id,
            sourceId = fresh.item.sourceId,
            title = fresh.item.title,
            publishedAt = null,
            duration = fresh.item.duration,
            mediaUrl = fresh.item.mediaUrl,
        ),
        PlayHandle.Podcast(),
    )

    private fun merged(phone: List<PlayableItem> = emptyList(), home: List<PlayableItem> = emptyList()) =
        YoursMerge.merge(phone, home, listOf(heat to fresh)).filterIsInstance<SearchHit.Yours>().single()

    @Test
    fun `a film held on the phone and on Jellyfin shows what Jellyfin says about it`() {
        val hit = merged(phone = listOf(staleCopy))

        assertEquals(fresh.item.description, hit.playable.item.description)
        assertEquals(fresh.item.thumbnailUrl, hit.playable.item.thumbnailUrl)
        assertEquals(setOf(YourPlace.PHONE, YourPlace.JELLYFIN), hit.places)
    }

    @Test
    fun `a film copied home and on Jellyfin shows what Jellyfin says about it`() {
        val hit = merged(home = listOf(staleCopy))

        assertEquals(fresh.item.description, hit.playable.item.description)
        assertEquals(setOf(YourPlace.HOME, YourPlace.JELLYFIN), hit.places)
    }

    @Test
    fun `however a Jellyfin film reaches search it is a picture, a Jellyfin item and not a listen`() {
        listOf(
            merged(),
            merged(phone = listOf(staleCopy)),
            merged(home = listOf(staleCopy)),
            merged(phone = listOf(staleCopy), home = listOf(staleCopy)),
        ).forEach { hit ->
            assertEquals(Picture.YES, hit.playable.picture)
            assertTrue(hit.playable.item.isJellyfin)
            assertEquals(null, hit.playable.item.author)
            assertEquals(fresh.item.contentKind, hit.playable.item.contentKind)
            assertEquals(fresh.item.sourceId, hit.playable.item.sourceId)
        }
    }

    @Test
    fun `a Jellyfin film that went through a backup, a pin or the Pi is still a picture and a Jellyfin item`() {
        val restored = requireNotNull(fresh.toBackup().toPlayable())

        assertEquals(Picture.YES, restored.picture)
        assertTrue(restored.item.isJellyfin)
        assertEquals(fresh.item.id, restored.item.id)
        assertEquals(SourceId("jellyfin:films"), restored.item.sourceId)
        assertEquals(fresh.item.mediaUrl, restored.item.mediaUrl)
        assertEquals(MediaItemId("jellyfin:${heat.id}"), restored.item.id)
    }
}
