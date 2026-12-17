package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.backup.BackupItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwitchOffWhenTimerEndsTest {

    private val tv = Target("lg-tv", "LG TV", TargetKind.TV)

    private fun item(id: String) = BackupItem(id, "feed", "Story $id", contentKind = "STANDARD", playbackType = "AUDIO")

    private fun state(sleep: TargetSleep?, at: Int = 1, ids: List<String> = listOf("a", "b", "c", "d")) = TargetState(
        tv,
        entries = ids.map { TargetEntry(item(it)) },
        at = at,
        canSwitchOff = true,
        sleep = sleep,
    )

    private val countdown = TargetSleep(
        SleepKind.AFTER_TIME,
        remainingMs = 754_321,
        title = null,
        fadeSeconds = 20,
        switchesOff = false,
    )

    @Test
    fun `with no timer armed the box shows the choice saved on the phone, ticked or not`() {
        assertEquals(SwitchOffBox(true, SwitchOffSource.SAVED_PREFERENCE), switchOffBox(null, saved = true))
        assertEquals(SwitchOffBox(false, SwitchOffSource.SAVED_PREFERENCE), switchOffBox(null, saved = false))
        assertEquals(
            SwitchOffBox(true, SwitchOffSource.SAVED_PREFERENCE),
            switchOffBox(TargetSleep(SleepKind.OFF, switchesOff = false), saved = true),
        )
    }

    @Test
    fun `with a timer armed the box shows what the Pi's timer will do, not the saved choice`() {
        assertEquals(
            SwitchOffBox(false, SwitchOffSource.PI_TIMER),
            switchOffBox(countdown, saved = true),
        )
        assertEquals(
            SwitchOffBox(true, SwitchOffSource.PI_TIMER),
            switchOffBox(countdown.copy(switchesOff = true), saved = false),
        )
        assertEquals(
            SwitchOffBox(true, SwitchOffSource.PI_TIMER),
            switchOffBox(TargetSleep(SleepKind.AFTER_ITEMS, itemsLeft = 2, switchesOff = true), saved = false),
        )
    }

    @Test
    fun `a tick with no timer armed sends nothing to the Pi`() {
        assertEquals(SwitchOffTick.NoTimer, switchOffTick(state(null), switchOff = true))
        assertEquals(SwitchOffTick.NoTimer, switchOffTick(state(TargetSleep(SleepKind.OFF)), switchOff = true))
    }

    @Test
    fun `a tick during a countdown updates that countdown, keeping its time left, fade and title`() {
        val tick = switchOffTick(state(countdown.copy(title = "nap")), switchOff = true)

        assertTrue("$tick", tick is SwitchOffTick.UpdateTimer)
        assertEquals(
            TargetSleepAsk(
                SleepKind.AFTER_TIME,
                seconds = 755,
                fadeSeconds = 20,
                title = "nap",
                switchOff = true,
                onlySwitchOff = true,
            ),
            (tick as SwitchOffTick.UpdateTimer).ask,
        )
    }

    @Test
    fun `an untick during a countdown asks for no switch off, and a countdown about to end still asks for a second`() {
        val tick = switchOffTick(state(countdown.copy(remainingMs = 0, switchesOff = true)), switchOff = false)

        val ask = (tick as SwitchOffTick.UpdateTimer).ask
        assertFalse(ask.switchOff)
        assertEquals(1, ask.seconds)
        assertTrue(ask.onlySwitchOff)
    }

    @Test
    fun `a tick during an after-items timer names the items left from the one playing`() {
        val sleep = TargetSleep(SleepKind.AFTER_ITEMS, itemsLeft = 2, title = "Bluey", fadeSeconds = 20)

        val ask = (switchOffTick(state(sleep, at = 1), switchOff = true) as SwitchOffTick.UpdateTimer).ask

        assertEquals(SleepKind.AFTER_ITEMS, ask.kind)
        assertEquals(listOf("b", "c"), ask.itemIds)
        assertEquals("Bluey", ask.title)
        assertEquals(20, ask.fadeSeconds)
        assertTrue(ask.switchOff)
        assertTrue(ask.onlySwitchOff)
    }

    @Test
    fun `an after-items timer whose items the phone cannot name sends nothing and says why`() {
        val sleep = TargetSleep(SleepKind.AFTER_ITEMS, itemsLeft = 3)

        val tooFew = switchOffTick(state(sleep, at = 2), switchOff = true)
        val nothingPlaying = switchOffTick(state(sleep, at = -1), switchOff = true)

        assertTrue("$tooFew", tooFew is SwitchOffTick.CannotNameItems)
        assertTrue("$nothingPlaying", nothingPlaying is SwitchOffTick.CannotNameItems)
        assertTrue(tooFew.why, tooFew.why.contains("nothing was sent"))
    }

    @Test
    fun `the update flag is left off the wire unless set, so every other ask reads as it did`() {
        val plain = TargetsJson.encodeToString(TargetSleepAsk.serializer(), TargetSleepAsk(SleepKind.AFTER_TIME, 60))
        val update = TargetsJson.encodeToString(
            TargetSleepAsk.serializer(),
            TargetSleepAsk(SleepKind.AFTER_TIME, 60, switchOff = true, onlySwitchOff = true),
        )

        assertFalse(plain, plain.contains("onlySwitchOff"))
        assertTrue(update, update.contains("\"onlySwitchOff\":true"))
        assertEquals(
            TargetSleepAsk(SleepKind.AFTER_TIME, 60, switchOff = true, onlySwitchOff = true),
            TargetsJson.decodeFromString(TargetSleepAsk.serializer(), update),
        )
    }
}
