package com.dewijones92.totum.ui.queue

import androidx.compose.runtime.mutableStateOf
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.queue.EditableQueue
import com.dewijones92.totum.queue.EditedQueue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueSurfaceJumpTest {

    private fun entry(id: String) = QueueEntry(
        PlayableItem(
            MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("s"),
                title = "Episode $id",
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
            ),
            PlayHandle.Podcast(),
        ),
    )

    private fun surface(snapshot: QueueSnapshot, activeItemId: MediaItemId? = null) = QueueSurface(
        queue = object : EditableQueue {
            override val name: String = "phone"
            override fun now(): QueueSnapshot = snapshot
            override fun can(edit: QueueEdit): Boolean = false
            override fun edit(edit: QueueEdit, beforePlaying: (QueueSnapshot) -> Unit): EditedQueue? = null
        },
        snapshot = snapshot,
        isPlaying = mutableStateOf(false),
        progress = mutableStateOf(null),
        onPlay = { _, _ -> },
        empty = {},
        activeItemId = activeItemId,
    )

    @Test
    fun `canJumpToCurrent is true when currentIndex points to a queue entry`() {
        val s = surface(QueueSnapshot(listOf(entry("a"), entry("b"), entry("c")), currentIndex = 1))

        assertTrue(s.canJumpToCurrent)
        assertEquals(1, s.jumpTargetIndex)
    }

    @Test
    fun `canJumpToCurrent stays true while casting when activeItemId matches a queue entry`() {
        val s = surface(
            QueueSnapshot(listOf(entry("a"), entry("b"), entry("c")), currentIndex = QueueSnapshot.NOTHING_PLAYING),
            activeItemId = MediaItemId("c"),
        )

        assertFalse(s.plays)
        assertTrue(s.canJumpToCurrent)
        assertEquals(2, s.jumpTargetIndex)
    }

    @Test
    fun `canJumpToCurrent falls back to remembered anchor when currentIndex is unset`() {
        val s = surface(
            QueueSnapshot(
                listOf(entry("a"), entry("b"), entry("c")),
                currentIndex = QueueSnapshot.NOTHING_PLAYING,
                anchor = MediaItemId("b"),
            ),
        )

        assertTrue(s.canJumpToCurrent)
        assertEquals(1, s.jumpTargetIndex)
    }

    @Test
    fun `canJumpToCurrent is false when nothing is playing and no anchor is set`() {
        val idle = surface(QueueSnapshot(listOf(entry("a"), entry("b")), currentIndex = QueueSnapshot.NOTHING_PLAYING))
        val empty = surface(QueueSnapshot(), activeItemId = MediaItemId("a"))

        assertFalse(idle.canJumpToCurrent)
        assertEquals(QueueSnapshot.NOTHING_PLAYING, idle.jumpTargetIndex)
        assertFalse(empty.canJumpToCurrent)
        assertEquals(QueueSnapshot.NOTHING_PLAYING, empty.jumpTargetIndex)
    }
}
