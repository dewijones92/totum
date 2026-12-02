package com.dewijones92.totum.ui.queue

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.TargetEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemotePlayingSpotTest {

    private fun entry(id: String, group: String? = null) = TargetEntry(
        BackupItem(
            id,
            "feed",
            id,
            mediaUrl = "https://example.com/$id.mp3",
            contentKind = "STANDARD",
            playbackType = "AUDIO",
        ),
        groupId = group,
        groupTitle = group,
    )

    private val queue = listOf(entry("a"), entry("b1", "B"), entry("b2", "B"), entry("c"), entry("a"))

    @Test
    fun `the playing entry is the lazy item below now playing, controls and the queue heading`() {
        assertEquals(3, REMOTE_ITEMS_ABOVE_ENTRIES)
        assertEquals(3, remotePlayingSpot(queue, 0)?.row)
        assertEquals(5, remotePlayingSpot(queue, 2)?.row)
        assertEquals(7, remotePlayingSpot(queue, 4)?.row)
    }

    @Test
    fun `a group heading shares its entry's lazy item, so it adds no row`() {
        assertEquals(
            remotePlayingSpot(queue, 1)!!.row - remotePlayingSpot(queue, 0)!!.row,
            1,
        )
    }

    @Test
    fun `the spot's key is the key the list gave that entry`() {
        assertEquals(remoteRowKey(queue[2], 2), remotePlayingSpot(queue, 2)?.key)
    }

    @Test
    fun `an item queued twice is told apart by its position`() {
        assertNotEquals(remotePlayingSpot(queue, 0)?.key, remotePlayingSpot(queue, 4)?.key)
        assertEquals("a#4", remotePlayingSpot(queue, 4)?.key)
    }

    @Test
    fun `nothing is playing when the cursor is off the queue`() {
        assertNull(remotePlayingSpot(queue, -1))
        assertNull(remotePlayingSpot(queue, queue.size))
        assertNull(remotePlayingSpot(emptyList(), 0))
    }
}
