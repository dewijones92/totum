package com.dewijones92.totum.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.playback.SeekRecordingPlayer
import com.dewijones92.totum.playback.SkipDirection
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(UnstableApi::class)
class ScreenControlsTest {

    private val phone = SeekRecordingPlayer()
    private val tv = SeekRecordingPlayer()
    private var current: Player? = phone.player
    private val skips = mutableListOf<SkipDirection>()
    private var jumps = 0
    private val controls = ScreenControls(
        ScreenSession(
            phone = phone.player,
            switchTo = {},
            current = { current },
            hasItem = { true },
            wantsAnItem = {},
            skip = { direction, _ -> skips += direction },
            jumped = { jumps++ },
            wentAway = { _, _ -> error("no device went away") },
        ),
        whoPlays = { "player" },
    )

    private fun press(vararg commands: ScreenTransportCommand) = commands.forEach { controls.run("pc-test", it) }

    @Test
    fun `the page's play and pause key pauses what plays, plays what is paused, and does nothing else`() {
        phone.playWhenReady = true
        press(ScreenTransportCommand.PlayPause)
        val whilePlaying = phone.calls.toList()
        phone.calls.clear()
        phone.playWhenReady = false
        press(ScreenTransportCommand.PlayPause)

        assertEquals(listOf("pause"), whilePlaying)
        assertEquals(listOf("play"), phone.calls)
        assertEquals(emptyList<SkipDirection>(), skips)
    }

    @Test
    fun `the page's back key only seeks the player back`() {
        press(ScreenTransportCommand.Back)

        assertEquals(listOf("seekBack"), phone.calls)
        assertEquals(emptyList<SkipDirection>(), skips)
    }

    @Test
    fun `the page's forward key only seeks the player forward`() {
        press(ScreenTransportCommand.Forward)

        assertEquals(listOf("seekForward"), phone.calls)
        assertEquals(emptyList<SkipDirection>(), skips)
    }

    @Test
    fun `the page's seek bar only seeks the player to the place asked for`() {
        press(ScreenTransportCommand.SeekTo(120_000))

        assertEquals(listOf("seekTo(120000)"), phone.calls)
        assertEquals(emptyList<SkipDirection>(), skips)
    }

    @Test
    fun `a jump asked for on the page is told, as one from a headset is, and nothing else is`() {
        press(ScreenTransportCommand.PlayPause, ScreenTransportCommand.Next)
        assertEquals(0, jumps)

        press(ScreenTransportCommand.Back, ScreenTransportCommand.Forward, ScreenTransportCommand.SeekTo(120_000))

        assertEquals(3, jumps)
    }

    @Test
    fun `the page's next key only asks the queue for the next item`() {
        press(ScreenTransportCommand.Next)

        assertEquals(listOf(SkipDirection.NEXT), skips)
        assertEquals(emptyList<String>(), phone.calls)
    }

    @Test
    fun `the page's previous key only asks the queue for the previous item`() {
        press(ScreenTransportCommand.Previous)

        assertEquals(listOf(SkipDirection.PREVIOUS), skips)
        assertEquals(emptyList<String>(), phone.calls)
    }

    @Test
    fun `while a TV plays, the page's keys act on the TV and leave the phone's own player alone`() {
        press(ScreenTransportCommand.Back)
        phone.calls.clear()
        current = tv.player
        tv.playWhenReady = true

        press(
            ScreenTransportCommand.PlayPause,
            ScreenTransportCommand.Back,
            ScreenTransportCommand.Forward,
            ScreenTransportCommand.SeekTo(5_000),
        )

        assertEquals(listOf("pause", "seekBack", "seekForward", "seekTo(5000)"), tv.calls)
        assertEquals(emptyList<String>(), phone.calls)
    }

    @Test
    fun `with no player yet the page's keys do nothing`() {
        current = null

        press(ScreenTransportCommand.PlayPause, ScreenTransportCommand.Next, ScreenTransportCommand.SeekTo(5_000))

        assertEquals(emptyList<String>(), phone.calls)
        assertEquals(emptyList<SkipDirection>(), skips)
    }
}
