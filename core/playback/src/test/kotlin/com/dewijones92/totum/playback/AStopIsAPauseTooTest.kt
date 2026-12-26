package com.dewijones92.totum.playback

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test

class AStopIsAPauseTooTest {

    private val phone = SeekRecordingPlayer()

    @Test
    fun `a stop also takes back the wish to play`() {
        phone.playWhenReady = true

        AStopIsAPauseToo.before(Player.COMMAND_STOP, phone.player, "the notification or lock screen")

        assertEquals(listOf("pause"), phone.calls)
    }

    @Test
    fun `a stop of something already paused changes nothing`() {
        AStopIsAPauseToo.before(Player.COMMAND_STOP, phone.player, "the notification or lock screen")

        assertEquals(emptyList<String>(), phone.calls)
    }

    @Test
    fun `any other command leaves the wish to play alone`() {
        phone.playWhenReady = true

        AStopIsAPauseToo.before(Player.COMMAND_SEEK_FORWARD, phone.player, "the app")

        assertEquals(emptyList<String>(), phone.calls)
    }
}
