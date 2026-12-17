package com.dewijones92.totum.ui.queue

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteQueueOpensOnPlayingTest {

    private fun entry(id: String) = TargetEntry(
        BackupItem(
            id,
            "feed",
            id,
            mediaUrl = "https://example.com/$id.mp3",
            contentKind = "STANDARD",
            playbackType = "AUDIO",
        ),
    )

    private val tv = TargetState(Target("lg", "LG TV", TargetKind.TV), listOf(entry("a"), entry("b")), at = 1)

    @Test
    fun `the page is ready to open on the playing row once a playing entry is known`() {
        assertTrue(remoteQueueShowsJump(tv))
    }

    @Test
    fun `the page waits while the device has no playing entry`() {
        assertFalse(remoteQueueShowsJump(tv.copy(at = -1)))
        assertFalse(remoteQueueShowsJump(tv.copy(entries = emptyList(), at = 0)))
    }

    @Test
    fun `the playing row's progress bar is how far through the item the device is`() {
        assertEquals(0.25f, tv.copy(positionMs = 150_000, durationMs = 600_000).progressOrNull()!!, 0.0001f)
    }

    @Test
    fun `no progress bar when the length is not known, or is zero`() {
        assertNull(tv.copy(positionMs = 5_000, durationMs = null).progressOrNull())
        assertNull(tv.copy(positionMs = 5_000, durationMs = 0).progressOrNull())
    }

    @Test
    fun `a position past the end is drawn as full, not past it`() {
        assertEquals(1f, tv.copy(positionMs = 700_000, durationMs = 600_000).progressOrNull()!!, 0.0001f)
    }
}
