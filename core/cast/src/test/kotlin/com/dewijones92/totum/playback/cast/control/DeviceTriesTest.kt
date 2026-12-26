package com.dewijones92.totum.playback.cast.control

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceTriesTest {

    private val tries = DeviceTries()

    @Test
    fun `the first item of a connection that fails is waited at`() {
        assertFalse(tries.failedAndMayMoveOn())
    }

    @Test
    fun `one failure after something played is passed over, the second in a row is not`() {
        tries.played()

        assertTrue(tries.failedAndMayMoveOn())
        assertFalse(tries.failedAndMayMoveOn())
        assertFalse(tries.failedAndMayMoveOn())
    }

    @Test
    fun `something that plays in between starts the count again`() {
        tries.played()
        tries.failedAndMayMoveOn()

        tries.played()

        assertTrue(tries.failedAndMayMoveOn())
    }

    @Test
    fun `a new connection has played nothing yet`() {
        tries.played()

        tries.newConnection()

        assertFalse(tries.failedAndMayMoveOn())
    }

    @Test
    fun `an item that was paused when it failed is waited at`() {
        tries.played()

        assertFalse(tries.failedAndMayMoveOn(wasToPlay = false))
    }
}
