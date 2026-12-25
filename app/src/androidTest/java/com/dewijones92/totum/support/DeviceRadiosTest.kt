package com.dewijones92.totum.support

import android.os.SystemClock
import com.dewijones92.totum.support.DeviceRadios.goOffline
import com.dewijones92.totum.support.DeviceRadios.goOnline
import com.dewijones92.totum.support.DeviceRadios.hasNetwork
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceRadiosTest {

    @After
    fun tearDown() = goOnline()

    @Test
    fun aCommandForTheRadiosHasEndedBeforeTheNextOneStarts() {
        val began = SystemClock.elapsedRealtime()

        DeviceRadios.switch("sleep 1", "sleep 1")

        val took = SystemClock.elapsedRealtime() - began
        assertTrue("two commands of a second each were over after ${took}ms", took >= 2 * A_SECOND_MS)
    }

    @Test
    fun switchedOnAndOffWithNothingInBetweenTheDeviceIsOffline() {
        repeat(ROUNDS) { round ->
            goOnline()
            // With a network there already this one returns at once, so that nothing comes before the switching off.
            goOnline()
            goOffline()
            assertFalse("round $round", hasNetwork())
        }
    }

    private companion object {
        const val A_SECOND_MS = 1_000L
        const val ROUNDS = 3
    }
}
