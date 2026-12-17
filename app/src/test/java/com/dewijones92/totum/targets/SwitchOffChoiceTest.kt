package com.dewijones92.totum.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.SwitchOffSource
import com.dewijones92.totum.data.targets.SwitchOffTick
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetSleep
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.switchOffBox
import com.dewijones92.totum.settings.InMemoryAppPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration

class SwitchOffChoiceTest {

    private class RecordingDeck : TargetDeck {
        val controls = mutableListOf<Pair<String, TargetControl>>()
        val switchOffs = mutableListOf<Pair<String, TargetSleepAsk>>()
        val notChanged = mutableListOf<String>()

        override fun act(id: String, control: TargetControl) {
            controls += id to control
        }

        override fun startSleep(id: String, duration: Duration, switchOff: Boolean) = Unit

        override fun sleepAfterItems(id: String, itemIds: List<String>, title: String?, switchOff: Boolean) = Unit

        override fun cancelSleep(id: String) = Unit

        override fun changeSleepSwitchOff(id: String, update: SwitchOffTick.UpdateTimer) {
            switchOffs += id to update.ask
        }

        override fun switchOffNotChanged(id: String, refusal: SwitchOffTick.CannotNameItems) {
            notChanged += id
        }
    }

    private val deck = RecordingDeck()
    private val preferences = InMemoryAppPreferences()
    private val choice = SwitchOffChoice(deck, preferences::setSwitchOffWhenTimerEnds)

    private val story = BackupItem("story-1", "feed", "A story", contentKind = "STANDARD", playbackType = "AUDIO")

    private fun tv(sleep: TargetSleep?) = TargetState(
        Target("lg-tv", "LG TV", TargetKind.TV),
        listOf(TargetEntry(story)),
        at = 0,
        canSwitchOff = true,
        sleep = sleep,
    )

    private fun saved() = "lg-tv" in preferences.settings.value.switchOffTargets

    private fun tick(state: TargetState, switchOff: Boolean) =
        choice.tick(state, switchOffBox(state.sleep, saved()), switchOff)

    @Test
    fun `a tick with no timer armed is kept on the phone for the next timer and sends nothing`() {
        tick(tv(null), switchOff = true)

        assertTrue(saved())
        assertEquals(emptyList<Pair<String, TargetControl>>(), deck.controls)
        assertEquals(SwitchOffSource.SAVED_PREFERENCE, switchOffBox(null, saved()).source)
        assertTrue(switchOffBox(null, saved()).checked)
    }

    @Test
    fun `an untick with no timer armed clears the saved choice`() {
        tick(tv(null), switchOff = true)
        tick(tv(null), switchOff = false)

        assertEquals(false, saved())
    }

    @Test
    fun `a tick during a countdown updates the Pi's timer through the sleep seam and is kept for the next one too`() {
        val armed = TargetSleep(SleepKind.AFTER_TIME, remainingMs = 600_000, fadeSeconds = 20, switchesOff = false)

        tick(tv(armed), switchOff = true)

        assertEquals(
            listOf(
                "lg-tv" to TargetSleepAsk(
                    SleepKind.AFTER_TIME,
                    seconds = 600,
                    fadeSeconds = 20,
                    switchOff = true,
                    onlySwitchOff = true,
                ),
            ),
            deck.switchOffs,
        )
        assertEquals("nothing goes round the sleep seam", emptyList<Pair<String, TargetControl>>(), deck.controls)
        assertTrue(saved())
    }

    @Test
    fun `a tick during an after-items timer the phone cannot name is not kept, sends nothing and says why`() {
        val armed = TargetSleep(SleepKind.AFTER_ITEMS, itemsLeft = 5, switchesOff = false)

        tick(tv(armed), switchOff = true)

        assertEquals(false, saved())
        assertEquals(emptyList<Pair<String, TargetSleepAsk>>(), deck.switchOffs)
        assertEquals(emptyList<Pair<String, TargetControl>>(), deck.controls)
        assertEquals(listOf("lg-tv"), deck.notChanged)
        assertEquals("the box shows the Pi's timer again", false, switchOffBox(armed, saved()).checked)
    }

    @Test
    fun `an untick the phone cannot name leaves the choice saved before it`() {
        preferences.setSwitchOffWhenTimerEnds("lg-tv", true)

        tick(tv(TargetSleep(SleepKind.AFTER_ITEMS, itemsLeft = 5, switchesOff = true)), switchOff = false)

        assertTrue(saved())
        assertEquals(listOf("lg-tv"), deck.notChanged)
    }

    @Test
    fun `the saved choice is per target`() {
        preferences.setSwitchOffWhenTimerEnds("lg-tv", true)
        preferences.setSwitchOffWhenTimerEnds("kodi", true)
        preferences.setSwitchOffWhenTimerEnds("kodi", false)

        assertEquals(setOf("lg-tv"), preferences.settings.value.switchOffTargets)
    }
}
