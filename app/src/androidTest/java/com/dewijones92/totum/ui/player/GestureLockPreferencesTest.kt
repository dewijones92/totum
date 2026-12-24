package com.dewijones92.totum.ui.player

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class GestureLockPreferencesTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var name = FIRST

    @Before
    @After
    fun leaveNothingBehind() {
        listOf(FIRST, SECOND, THIRD).forEach { context.deleteSharedPreferences(it) }
    }

    private fun preferences(called: String) = context.getSharedPreferences(called, Context.MODE_PRIVATE)

    private fun file(called: String) = File(context.dataDir, "shared_prefs/$called.xml")

    private fun lock() = GestureLock(SharedPrefsGestureLockStore(preferences(name)))

    private fun lockReadBackFromDiskAs(next: String): GestureLock {
        assertTrue("the preferences were not written", preferences(name).edit().commit())
        file(name).copyTo(file(next), overwrite = true)
        name = next
        return lock()
    }

    @Test
    fun swipesSwitchedOffAreStillOffWhenReadBackFromTheDiskAndSoAreSwipesSwitchedBackOn() {
        assertFalse(lock().swipesOff.value)
        lock().toggleSwipes("a test")

        val afterRestart = lockReadBackFromDiskAs(SECOND)
        assertTrue("the swipes came back on by themselves", afterRestart.swipesOff.value)
        assertFalse("switching the swipes off also locked the screen", afterRestart.locked.value)
        afterRestart.toggleSwipes("a test")

        assertFalse("the swipes did not stay on", lockReadBackFromDiskAs(THIRD).swipesOff.value)
    }

    @Test
    fun aPadlockSetByTheVersionBeforeTheSwipesSwitchIsStillOn() {
        assertTrue(preferences(FIRST).edit().putBoolean("locked", true).commit())

        val afterTheUpdate = lockReadBackFromDiskAs(SECOND)
        assertTrue("the padlock was lost in the update", afterTheUpdate.locked.value)
        assertFalse("the padlock also switched the swipes off", afterTheUpdate.swipesOff.value)
    }

    private companion object {
        const val FIRST = "gesture_lock_test"
        const val SECOND = "gesture_lock_test_after_a_restart"
        const val THIRD = "gesture_lock_test_after_two_restarts"
    }
}
