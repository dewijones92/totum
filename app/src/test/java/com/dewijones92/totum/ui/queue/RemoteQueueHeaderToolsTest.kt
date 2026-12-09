package com.dewijones92.totum.ui.queue

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteQueueHeaderToolsTest {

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

    private fun deck(at: Int, vararg ids: String) =
        TargetState(Target("soundbar", "Soundbar", TargetKind.SPEAKER), entries = ids.map(::entry), at = at)

    @Test
    fun `the jump tool is offered only while the device has an item to jump to`() {
        assertTrue(remoteQueueShowsJump(deck(0, "a", "b")))
        assertTrue(remoteQueueShowsJump(deck(1, "a", "b")))
        assertFalse("nothing is current", remoteQueueShowsJump(deck(-1, "a", "b")))
        assertFalse("the queue ran out", remoteQueueShowsJump(deck(2, "a", "b")))
        assertFalse("nothing queued", remoteQueueShowsJump(deck(0)))
    }
}
