package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.PlayableItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.concurrent.thread

class BrokenOffPlacesTest {

    private val places = BrokenOffPlaces("bar")

    private fun BackupItem.of(kind: MediaContentKind): PlayableItem {
        val playable = checkNotNull(toPlayable())
        return playable.copy(item = playable.item.copy(contentKind = kind))
    }

    private fun podcast(id: String = "a", kind: MediaContentKind = MediaContentKind.STANDARD) = podcastItem(id).of(kind)

    private fun video(kind: MediaContentKind = MediaContentKind.STANDARD) = youtubeItem("a").of(kind)

    private fun breaks(
        item: PlayableItem,
        atMs: Long = 80_000,
        lengthMs: Long? = 180_000,
        live: Boolean = false,
    ): Long? {
        val id = item.item.id.value
        places.started(id, 0)
        places.brokeOff(SoundBreak(item, atMs, lengthMs, live, heard = true, unreachable = false))
        return places.placeOf(id)
    }

    @Test
    fun `a podcast and an audiobook keep their place, however short they are`() {
        assertEquals(80_000L, breaks(podcast()))
        assertEquals(80_000L, breaks(podcast(kind = MediaContentKind.AUDIOBOOK)))
    }

    @Test
    fun `a song keeps nothing, and neither does a live item`() {
        assertNull(breaks(podcast(kind = MediaContentKind.MUSIC)))
        assertNull(breaks(video(MediaContentKind.MUSIC), atMs = 1_000_000, lengthMs = 3_600_000))
        assertNull(breaks(video(MediaContentKind.LIVE), lengthMs = null, live = true))
        assertNull(breaks(video(MediaContentKind.LIVE), lengthMs = 3_600_000, live = true))
        assertEquals("only being live lost it", 80_000L, breaks(video(MediaContentKind.LIVE), lengthMs = 3_600_000))
    }

    @Test
    fun `a video keeps its place from ten minutes on, because a shorter one may be a song`() {
        assertNull(breaks(video(), lengthMs = 599_999))
        assertEquals(80_000L, breaks(video(), lengthMs = 600_000))
        assertEquals("a length nobody knows is no reason", 80_000L, breaks(video(), lengthMs = null))
    }

    @Test
    fun `a short video nothing was heard of keeps the place it was to start at, until the sixth time`() {
        fun fails(heard: Boolean = false, unreachable: Boolean = false): Long? {
            places.started("a", 80_000)
            places.brokeOff(SoundBreak(video(), 80_000, 180_000, live = false, heard, unreachable))
            return places.placeOf("a")
        }
        repeat(5) { assertEquals("time ${it + 1}", 80_000L, fails()) }
        assertNull(fails())

        assertEquals(80_000L, fails(unreachable = true))
        assertNull("some of it was heard, so it may be a song", fails(heard = true, unreachable = true))
    }

    @Test
    fun `nothing is kept for the first five seconds or the very end`() {
        assertNull(breaks(podcast(), atMs = 4_999))
        assertEquals(5_000L, breaks(podcast(), atMs = 5_000))
        assertNull(breaks(podcast(), atMs = 3_590_000, lengthMs = 3_600_000))
    }

    @Test
    fun `the 50 newest are held, here and after a restart`() {
        repeat(60) { breaks(podcast("i$it")) }

        val newest = (10 until 60).map { "i$it" }
        assertEquals(newest, places.saved().map { it.itemId })

        val again = BrokenOffPlaces("bar").apply {
            restore((0 until 10).map { BrokenOffPlace("i$it", 80_000) } + places.saved())
        }
        assertEquals(newest, again.saved().map { it.itemId })
    }

    @Test
    fun `a save at shutdown, which may not wait for the deck, always reads whole places`() {
        repeat(50) { breaks(podcast("i$it")) }
        val changing = thread {
            var round = 0
            while (!Thread.currentThread().isInterrupted) breaks(podcast("i${round++ % 60}"))
        }
        try {
            repeat(5_000) {
                val saved = places.saved().map { place -> place.itemId }
                assertEquals("each item once in $saved", saved.toSet().size, saved.size)
                assertTrue("${saved.size} places", saved.size in 49..50)
            }
        } finally {
            changing.interrupt()
            changing.join()
        }
    }

    @Test
    fun `an item that breaks off again further on is held once, at the newer place, as the newest`() {
        breaks(podcast("a"), atMs = 80_000)
        breaks(podcast("b"), atMs = 80_000)
        breaks(podcast("a"), atMs = 120_000)

        assertEquals(listOf("b" to 80_000L, "a" to 120_000L), places.saved().map { it.itemId to it.placeMs })
    }
}
