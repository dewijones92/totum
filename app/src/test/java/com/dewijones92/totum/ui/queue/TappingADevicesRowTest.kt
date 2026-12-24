package com.dewijones92.totum.ui.queue

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.SwitchOffTick
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.targets.TargetDeck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration

class TappingADevicesRowTest {

    private class RecordingDeck : TargetDeck {
        val controls = mutableListOf<TargetControl>()

        override fun act(id: String, control: TargetControl) {
            controls += control
        }

        override fun startSleep(id: String, duration: Duration, switchOff: Boolean) = Unit

        override fun sleepAfterItems(id: String, itemIds: List<String>, title: String?, switchOff: Boolean) = Unit

        override fun cancelSleep(id: String) = Unit

        override fun changeSleepSwitchOff(id: String, update: SwitchOffTick.UpdateTimer) = Unit

        override fun switchOffNotChanged(id: String, refusal: SwitchOffTick.CannotNameItems) = Unit
    }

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

    private val state = TargetState(
        Target("lg", "LG TV", TargetKind.TV),
        listOf(entry("a"), entry("b"), entry("c"), entry("d")),
        at = 1,
    )
    private val deck = RecordingDeck()

    @Test
    fun `another row jumps to its place in the device's own list, by its id`() {
        deck.playRow(state, MediaItemId("d"))

        assertEquals(TargetControl(TargetAction.JUMP, index = 3, itemId = "d"), deck.controls.single())
    }

    @Test
    fun `the playing row keeps playing, and plays again when the device is paused`() {
        deck.playRow(state.copy(playing = true), MediaItemId("b"))
        assertEquals(emptyList<TargetControl>(), deck.controls)

        deck.playRow(state.copy(playing = false), MediaItemId("b"))
        assertEquals(TargetControl(TargetAction.PLAY), deck.controls.single())
    }

    @Test
    fun `a row that has left the device's queue sends nothing`() {
        deck.playRow(state, MediaItemId("gone"))

        assertEquals(emptyList<TargetControl>(), deck.controls)
    }

    @Test
    fun `the playing row's progress is how far through the item the device is, and never past the end`() {
        assertEquals(0.25f, state.copy(positionMs = 150_000, durationMs = 600_000).progressOrNull()!!, 0.0001f)
        assertEquals(1f, state.copy(positionMs = 700_000, durationMs = 600_000).progressOrNull()!!, 0.0001f)
        assertNull(state.copy(positionMs = 5_000, durationMs = null).progressOrNull())
        assertNull(state.copy(positionMs = 5_000, durationMs = 0).progressOrNull())
    }
}
