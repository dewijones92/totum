package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import com.dewijones92.totum.playback.cast.control.CastLoad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class APhotoWhileAnItemPlaysThereTest {

    private val control = FakeCastControl()
    private val refused = mutableListOf<NearbyRefusal>()
    private var failures = 0
    private val player = bridge(onRefused = { refused += it }, onPhotoFailed = { failures++ })

    private fun showsAPhoto() = player.showInstead("boat.jpg") {
        CastLoad("http://phone/c/photo/original.jpg", "image/jpeg", "A boat", 0L, picture = true)
    }

    private fun playsThenAPhoto() {
        player.attach(control)
        player.playsFromTheApp("film", startAtMs = 30_000L)
        control.hears(player, positionMs = 45_000L)
        showsAPhoto()
    }

    @Test
    fun `the item waits at its place, and goes on from there when it is played again`() {
        playsThenAPhoto()

        assertEquals(listOf("film", "photo"), control.loads)
        assertFalse(player.snapshot().playWhenReady)
        assertEquals(Player.STATE_READY, player.snapshot().playbackState)

        player.setPlayWhenReady(true)
        assertEquals(listOf("film", "photo", "film"), control.loads)
        assertTrue(control.calls.last { it.startsWith("load:") }.endsWith("|45000"))
    }

    @Test
    fun `a photo that ends or fails says nothing about the item`() {
        playsThenAPhoto()

        control.onEnded(false)
        assertEquals(0, failures)
        control.onEnded(true)

        assertEquals(1, failures)
        assertEquals(emptyList<NearbyRefusal>(), refused)
        assertEquals(Player.STATE_READY, player.snapshot().playbackState)
    }

    @Test
    fun `taking it away stops the TV once, and with nothing up it does nothing`() {
        playsThenAPhoto()

        player.clearWhatIsShownInstead()
        player.clearWhatIsShownInstead()

        assertEquals(1, control.calls.count { it == "stop" })
    }

    @Test
    fun `a TV on which nothing plays shows a photo too`() {
        player.attach(control)
        showsAPhoto()

        assertEquals(listOf("photo"), control.loads)
        assertEquals(Player.STATE_IDLE, player.snapshot().playbackState)
    }
}
