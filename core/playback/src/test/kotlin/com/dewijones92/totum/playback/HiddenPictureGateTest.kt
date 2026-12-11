package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenPictureGateTest {

    private fun look(
        nowMs: Long,
        surface: Boolean,
        inUse: Boolean = true,
        noPicture: Boolean = false,
        videoTrack: Boolean = true,
    ) = HiddenPictureGate.Look(nowMs, surface, inUse, noPicture, videoTrack)

    @Test
    fun `the video track goes off once no surface has been there for the grace`() {
        val gate = HiddenPictureGate(graceMs = 3_000)

        assertNull("the moment the surface goes", gate.look(look(1_000, surface = false)))
        assertNull("2.9 s later", gate.look(look(3_900, surface = false)))
        val move = gate.look(look(4_000, surface = false))

        assertEquals(HiddenPictureGate.Move.Off(noSurfaceMs = 3_000), move)
        assertTrue(gate.off)
    }

    @Test
    fun `a surface that comes back inside the grace means the track never goes off`() {
        val gate = HiddenPictureGate(graceMs = 3_000)
        gate.look(look(0, surface = false))
        assertNull(gate.look(look(2_500, surface = true)))

        assertNull("the clock starts again", gate.look(look(2_600, surface = false)))
        assertNull(gate.look(look(5_000, surface = false)))
        assertFalse(gate.off)
        assertEquals(HiddenPictureGate.Move.Off(3_000), gate.look(look(5_600, surface = false)))
    }

    @Test
    fun `the track comes back on the moment a surface returns`() {
        val gate = HiddenPictureGate(graceMs = 3_000)
        gate.look(look(0, surface = false))
        gate.look(look(3_000, surface = false))
        assertTrue(gate.off)

        val move = gate.look(look(60_000, surface = true))

        assertTrue(move is HiddenPictureGate.Move.On)
        assertEquals("a surface returned", move?.why)
        assertFalse(gate.off)
    }

    @Test
    fun `a stay off is one move, not one per look`() {
        val gate = HiddenPictureGate(graceMs = 3_000)
        gate.look(look(0, surface = false))
        gate.look(look(3_000, surface = false))

        assertNull(gate.look(look(5_000, surface = false)))
        assertNull(gate.look(look(9_000, surface = false)))
    }

    @Test
    fun `never off while a cast, Pi or TV target is the player in use`() {
        val gate = HiddenPictureGate(graceMs = 3_000)

        assertNull(gate.look(look(0, surface = false, inUse = false)))
        assertNull(gate.look(look(10_000, surface = false, inUse = false)))
        assertFalse(gate.off)

        val sameOnThePhone = HiddenPictureGate(graceMs = 3_000)
        sameOnThePhone.look(look(0, surface = false))
        assertEquals(HiddenPictureGate.Move.Off(10_000), sameOnThePhone.look(look(10_000, surface = false)))
    }

    @Test
    fun `handing over to a cast target while off puts the track back on`() {
        val gate = HiddenPictureGate(graceMs = 3_000)
        gate.look(look(0, surface = false))
        gate.look(look(3_000, surface = false))

        val move = gate.look(look(4_000, surface = false, inUse = false))

        assertEquals("another player is in use (a cast, Pi or TV target)", move?.why)
        assertFalse(gate.off)
    }

    @Test
    fun `never off for an item that has no picture, or a stream with no video track`() {
        val gate = HiddenPictureGate(graceMs = 3_000)

        assertNull(gate.look(look(0, surface = false, noPicture = true)))
        assertNull(gate.look(look(10_000, surface = false, noPicture = true)))
        assertNull(gate.look(look(20_000, surface = false, videoTrack = false)))
        assertNull(gate.look(look(30_000, surface = false, videoTrack = false)))
        assertFalse(gate.off)
    }

    @Test
    fun `a new item starts on and gets the whole grace again, so a page about to attach its surface is not raced`() {
        val gate = HiddenPictureGate(graceMs = 3_000)
        gate.look(look(0, surface = false))
        gate.look(look(3_000, surface = false))
        assertTrue(gate.off)

        gate.itemChanged()

        assertFalse(gate.off)
        assertNull(gate.look(look(8_000, surface = false)))
        assertNull(gate.look(look(10_900, surface = false)))
        assertEquals(HiddenPictureGate.Move.Off(noSurfaceMs = 3_000), gate.look(look(11_000, surface = false)))
    }

    @Test
    fun `it says when to look again while the grace is running, and not otherwise`() {
        val gate = HiddenPictureGate(graceMs = 3_000)

        assertNull("no look yet", gate.nextLookInMs(0))
        gate.look(look(1_000, surface = false))
        assertEquals(1_500L, gate.nextLookInMs(2_500))
        gate.look(look(4_000, surface = false))
        assertNull("already off", gate.nextLookInMs(5_000))
        gate.look(look(6_000, surface = true))
        assertNull("surface there", gate.nextLookInMs(7_000))
    }

    @Test
    fun `a picture parked off still counts as video, so the screen that would show it stays up`() {
        assertTrue(HiddenPictureGate.hasVideo(trackSelected = false, parked = true))
        assertTrue(HiddenPictureGate.hasVideo(trackSelected = true, parked = false))
        assertFalse(HiddenPictureGate.hasVideo(trackSelected = false, parked = false))
    }
}
