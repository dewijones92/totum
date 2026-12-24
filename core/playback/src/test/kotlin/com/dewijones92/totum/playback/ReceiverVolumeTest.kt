package com.dewijones92.totum.playback

import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReceiverVolumeTest {

    private var type = DeviceInfo.PLAYBACK_TYPE_REMOTE
    private var max = 20
    private var givesItsVolume = true

    private val player = stubPlayer { method, args ->
        when (method) {
            "getDeviceInfo" -> DeviceInfo.Builder(type).setMaxVolume(max).build()
            "isCommandAvailable" -> args.single() == Player.COMMAND_GET_DEVICE_VOLUME && givesItsVolume
            "getDeviceVolume" -> 7
            "isDeviceMuted" -> true
            else -> Unanswered
        }
    }

    @Test
    fun `a TV's volume is its own level, out of its own top, and whether it is muted`() {
        assertEquals(CastVolume(level = 7, max = 20, muted = true), player.receiverVolume())
    }

    @Test
    fun `the phone's own volume is never shown as a TV's`() {
        type = DeviceInfo.PLAYBACK_TYPE_LOCAL

        assertNull(player.receiverVolume())
    }

    @Test
    fun `a TV that does not give its volume, or has no range, shows none`() {
        givesItsVolume = false
        assertNull(player.receiverVolume())

        givesItsVolume = true
        max = 0
        assertNull(player.receiverVolume())
    }
}
