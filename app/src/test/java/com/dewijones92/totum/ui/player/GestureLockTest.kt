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

    private class CountingStore(initial: Boolean = false) : GestureLockStore {
        private var held = initial
        var saves = 0
            private set

        override fun load(): Boolean = held

        override fun save(locked: Boolean) {
            saves++
            held = locked
        }

        override fun tipShown(): Boolean = true

        override fun saveTipShown() = Unit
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
        assertTrue(store.load())

        lock.toggle("a long-press")
        assertFalse(lock.locked.value)
        assertFalse(store.load())
        assertEquals(2, store.saves)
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
        assertEquals(0, store.saves)

        lock.set(true, "a long-press")
        lock.set(true, "asked again")
        assertEquals(1, store.saves)
    }
}
