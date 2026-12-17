package com.dewijones92.totum.ui

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.SwitchOffTick
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.targets.TargetDeck
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration

class TargetQueueControlsTest {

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
    fun `up next is what follows the playing entry`() {
        val controls = targetQueueControls(state, deck)

        assertEquals(listOf("c", "d"), controls.upNext.map { it.item.item.id.value })
    }

    @Test
    fun `playing an up next row jumps to that row's place in the whole queue`() {
        targetQueueControls(state, deck).onPlay(1)

        assertEquals(TargetControl(TargetAction.JUMP, index = 3, itemId = "d"), deck.controls.single())
    }

    @Test
    fun `removing an up next row removes that row's place in the whole queue`() {
        targetQueueControls(state, deck).onRemove(0)

        assertEquals(TargetControl(TargetAction.REMOVE, index = 2, itemId = "c"), deck.controls.single())
    }

    @Test
    fun `a row that is not there does nothing`() {
        val controls = targetQueueControls(state, deck)

        controls.onPlay(5)
        controls.onRemove(-1)

        assertEquals(emptyList<TargetControl>(), deck.controls)
    }

    @Test
    fun `nothing is up next when the last entry is playing`() {
        assertEquals(emptyList<Any>(), targetQueueControls(state.copy(at = 3), deck).upNext)
    }
}
