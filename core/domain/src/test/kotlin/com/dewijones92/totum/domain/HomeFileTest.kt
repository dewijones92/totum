package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

class HomeFileTest {

    private fun phoneItem(kind: PhoneMediaKind, path: String, title: String = "Five Hungry Ants"): PlayableItem {
        val entry = PhoneMediaEntry(
            kind = kind,
            key = PhoneMediaIds.keyOf("f-1", path),
            title = title,
            path = path,
            uri = "content://x/1",
            durationMs = 95_000,
            artist = "Kids Songs",
        )
        return entry.toPlayableOrNull()!!
    }

    @Test
    fun `the Pi's id for a phone file is stable and carries no part of the phone path`() {
        val path = "/storage/emulated/0/Music/Kids/ants.m4a"

        val first = phoneItem(PhoneMediaKind.AUDIO, path).phoneFileForThePi()!!
        val again = phoneItem(PhoneMediaKind.AUDIO, path).phoneFileForThePi()!!

        assertEquals(first.playable.item.id, again.playable.item.id)
        assertTrue(first.playable.item.id.value.startsWith("home-file:audio:"))
        for (part in listOf("storage", "Music", "Kids", "ants", "emulated")) {
            assertFalse(part, part in first.playable.item.id.value)
        }
    }

    @Test
    fun `two files get two ids, and the same bytes elsewhere on the phone is a different file`() {
        val a = phoneItem(PhoneMediaKind.AUDIO, "/storage/emulated/0/Music/a.m4a").phoneFileForThePi()!!
        val b = phoneItem(PhoneMediaKind.AUDIO, "/storage/emulated/0/Music/b.m4a").phoneFileForThePi()!!

        assertNotEquals(a.playable.item.id, b.playable.item.id)
    }

    @Test
    fun `the item for the Pi keeps what a list shows and drops anything that says where it was on the phone`() {
        val source = phoneItem(PhoneMediaKind.AUDIO, "/storage/emulated/0/Music/ants.m4a")

        val forThePi = source.phoneFileForThePi()!!

        val item = forThePi.playable.item
        assertEquals("Five Hungry Ants", item.title)
        assertEquals("Kids Songs", item.author)
        assertEquals(95.seconds, item.duration)
        assertEquals(source.item.contentKind, item.contentKind)
        assertNull(item.thumbnailUrl)
        assertNull(item.mediaUrl)
        assertEquals(PlayHandle.Podcast(), forThePi.playable.handle)
        assertEquals("/storage/emulated/0/Music/ants.m4a", forThePi.phonePath)
        assertFalse(item.id.isOnThisPhone)
    }

    @Test
    fun `a Pi audio file shows no picture and a Pi video does`() {
        val audio = phoneItem(PhoneMediaKind.AUDIO, "/storage/emulated/0/Music/a.m4a").phoneFileForThePi()!!
        val video = phoneItem(PhoneMediaKind.VIDEO, "/storage/emulated/0/Movies/v.mp4").phoneFileForThePi()!!

        assertEquals(Picture.NO, audio.playable.item.picture)
        assertEquals(Picture.YES, video.playable.item.picture)
        assertTrue(audio.audioOnly)
        assertFalse(video.audioOnly)
    }

    @Test
    fun `a photo, or an item that is not on this phone, has no copy for the Pi`() {
        val photo = PhoneMediaEntry(
            kind = PhoneMediaKind.PHOTO,
            key = PhoneMediaIds.keyOf("f-2", "/storage/emulated/0/DCIM/a.jpg"),
            title = "a",
            path = "/storage/emulated/0/DCIM/a.jpg",
            uri = "content://x/2",
        ).toPlayableOrNull()
        assertNull(photo?.phoneFileForThePi())

        val web = PlayableItem(
            MediaItem(MediaItemId("abcdefghijk"), SourceId("yt"), "A film", publishedAt = null, duration = null),
            PlayHandle.Podcast(),
        )
        assertNull(web.phoneFileForThePi())
    }

    @Test
    fun `the kind is read back from the id`() {
        val id = phoneItem(
            PhoneMediaKind.VIDEO,
            "/storage/emulated/0/Movies/v.mp4"
        ).phoneFileForThePi()!!.playable.item.id

        assertEquals(PhoneMediaKind.VIDEO, HomeFileIds.kindOf(id.value))
        assertNull(HomeFileIds.kindOf("phone:video:x"))
        assertNull(HomeFileIds.kindOf("home-file:photo:x"))
        assertNotNull(HomeFileIds.kindOf("home-file:audio:abc"))
    }
}
