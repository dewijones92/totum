package com.dewijones92.totum.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gesture lock's one promise: on means on — across videos, fullscreen sessions and
 * restarts — until the user switches it off. These tests pin the state half of that
 * (the store round-trip IS the restart); the stage half is that the drags are not
 * attached while locked, which a JVM test cannot see.
 */
class GestureLockTest {

    private class CountingStore(private val inner: GestureLockStore = InMemoryGestureLockStore()) :
        GestureLockStore by inner {
        val saves = mutableListOf<Pair<GestureLockFlag, Boolean>>()

        override fun save(flag: GestureLockFlag, on: Boolean) {
            saves += flag to on
            inner.save(flag, on)
        }
    }

    @Test
    fun `starts unlocked when nothing was ever saved`() {
        assertFalse(GestureLock(InMemoryGestureLockStore()).locked.value)
    }

    @Test
    fun `starts locked when the store says so - the lock survives a restart`() {
        val store = InMemoryGestureLockStore()
        val beforeRestart = GestureLock(store)
        assertFalse(beforeRestart.locked.value)

        beforeRestart.toggle("a 3-second hold")
        assertTrue(beforeRestart.locked.value)

        val afterRestart = GestureLock(store)
        assertTrue(afterRestart.locked.value)
    }

    @Test
    fun `toggling writes through to the store at once, not on some later flush`() {
        val store = CountingStore()
        val lock = GestureLock(store)

        lock.toggle("a long-press")
        assertTrue(lock.locked.value)
        assertTrue(store.load(GestureLockFlag.LOCKED))

        lock.toggle("a long-press")
        assertFalse(lock.locked.value)
        assertFalse(store.load(GestureLockFlag.LOCKED))
        assertEquals(2, store.saves.size)
    }

    @Test
    fun `a fresh lock over the same store sees what the last one left`() {
        val store = InMemoryGestureLockStore()
        GestureLock(store).set(true, "a long-press")

        assertTrue(GestureLock(store).locked.value)
    }

    @Test
    fun `the tip about the button is given once, and not again after a restart`() {
        val store = InMemoryGestureLockStore()
        val lock = GestureLock(store)

        assertTrue(lock.takeTip())
        assertFalse(lock.takeTip())
        assertFalse(GestureLock(store).takeTip())
    }

    @Test
    fun `setting the state it already has writes nothing`() {
        val store = CountingStore()
        val lock = GestureLock(store)

        lock.set(false, "asked again")
        assertEquals(0, store.saves.size)

        lock.set(true, "a long-press")
        lock.set(true, "asked again")
        assertEquals(1, store.saves.size)
    }

    @Test
    fun `the brightness and volume swipes are on when nothing was ever saved`() {
        assertFalse(GestureLock(InMemoryGestureLockStore()).swipesOff.value)
    }

    @Test
    fun `swipes switched off stay off after a restart, and so do swipes switched back on`() {
        val store = InMemoryGestureLockStore()

        GestureLock(store).toggleSwipes("a hold")
        val afterRestart = GestureLock(store)
        assertTrue(afterRestart.swipesOff.value)

        afterRestart.toggleSwipes("a hold")
        assertFalse(GestureLock(store).swipesOff.value)
    }

    @Test
    fun `setting the swipes to what they already are writes nothing`() {
        val store = CountingStore()
        val lock = GestureLock(store)

        lock.setSwipesOff(false, "asked again")
        assertEquals(0, store.saves.size)

        lock.setSwipesOff(true, "a hold")
        lock.setSwipesOff(true, "asked again")
        assertEquals(listOf(GestureLockFlag.SWIPES_OFF to true), store.saves)
    }

    @Test
    fun `the padlock and the swipes switch never change each other`() {
        val store = InMemoryGestureLockStore()
        val lock = GestureLock(store)

        lock.toggleSwipes("a hold")
        assertFalse(lock.locked.value)

        lock.toggle("the padlock button")
        lock.toggle("the corner")
        assertTrue(lock.swipesOff.value)

        lock.toggle("the padlock button")
        lock.toggleSwipes("a hold")
        assertTrue(lock.locked.value)
        assertTrue(GestureLock(store).locked.value)
        assertFalse(GestureLock(store).swipesOff.value)
    }

    @Test
    fun `the names the flags are saved under are the ones already on people's devices`() {
        assertEquals(
            listOf("locked", "tip-shown", "swipes-off", "clock-locked"),
            GestureLockFlag.entries.map { it.key },
        )
    }

    @Test
    fun `a report says how both switches stand`() {
        val lock = GestureLock(InMemoryGestureLockStore())
        lock.toggleSwipes("a hold")

        assertEquals(
            mapOf("player.padlock" to "unlocked", "player.brightnessAndVolumeSwipes" to "off"),
            lock.diagnostics(),
        )
    }
}
