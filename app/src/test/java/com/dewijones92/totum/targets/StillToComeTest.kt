package com.dewijones92.totum.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import org.junit.Assert.assertEquals
import org.junit.Test

class StillToComeTest {

    private fun entry(id: String, playbackType: String = "AUDIO") = TargetEntry(
        BackupItem(
            id,
            "feed",
            id,
            mediaUrl = "https://example.com/$id.mp3",
            contentKind = "STANDARD",
            playbackType = playbackType,
        ),
    )

    private fun deck(at: Int, vararg entries: TargetEntry) =
        TargetState(Target("lg", "LG TV", TargetKind.TV), entries.toList(), at = at)

    private fun ids(state: TargetState) = state.stillToCome().map { it.value.item.itemId }

    @Test
    fun `still to come is what follows the current entry, not the played ones or the current one`() {
        val state = deck(2, entry("a"), entry("b"), entry("c"), entry("d"), entry("e"))

        assertEquals(listOf("d", "e"), ids(state))
        assertEquals("each keeps its place in the whole queue", listOf(3, 4), state.stillToCome().map { it.index })
    }

    @Test
    fun `with nothing current everything is still to come`() {
        assertEquals(listOf("a", "b"), ids(deck(-1, entry("a"), entry("b"))))
    }

    @Test
    fun `nothing is still to come when the last entry is current or the queue ran out`() {
        assertEquals(emptyList<String>(), ids(deck(1, entry("a"), entry("b"))))
        assertEquals(emptyList<String>(), ids(deck(2, entry("a"), entry("b"))))
    }

    @Test
    fun `an entry the phone cannot play is not counted`() {
        val state = deck(0, entry("a"), entry("b"), entry("broken", playbackType = "VIDEO"), entry("c"))

        assertEquals(listOf("b", "c"), ids(state))
    }
}
