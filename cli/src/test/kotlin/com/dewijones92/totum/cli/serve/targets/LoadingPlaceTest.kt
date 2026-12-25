package com.dewijones92.totum.cli.serve.targets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadingPlaceTest {

    private var now = 10_000L
    private val place = LoadingPlace("tv") { now }

    @Test
    fun `with nothing loading the receiver's word is passed through, unreadable included`() {
        assertEquals(42L, place.place(42, playing = true))
        assertNull(place.place(null, playing = true))
        assertFalse(place.isLoading)
    }

    @Test
    fun `a zero or unreadable receiver does not count as having reached a later place`() {
        place.begin(3_000, receiverMs = 0, because = "test")

        assertEquals(3_000L, place.place(0, playing = true))
        assertEquals(3_000L, place.place(null, playing = true))
        assertTrue(place.isLoading)
    }

    @Test
    fun `a receiver within five seconds before the asked-for place has reached it`() {
        place.begin(117_997, receiverMs = 0, because = "test")

        assertEquals(117_997L, place.place(100_000, playing = true))
        assertEquals(113_000L, place.place(113_000, playing = true))
        assertFalse(place.isLoading)
        assertEquals("once reached it stays the receiver's word", 20L, place.place(20, playing = true))
    }

    @Test
    fun `a load from the start is reached at once`() {
        place.begin(0, receiverMs = null, because = "test")

        assertEquals(0L, place.place(0, playing = true))
        assertFalse(place.isLoading)
    }

    @Test
    fun `a paused deck keeps the asked-for place however long it waits`() {
        place.begin(117_997, receiverMs = 0, because = "test")
        now += 600_000

        assertEquals(117_997L, place.place(0, playing = false))
        assertTrue(place.isLoading)
    }

    @Test
    fun `a playing deck believes the receiver again after two minutes`() {
        place.begin(117_997, receiverMs = 0, because = "test")
        now += 119_000
        assertEquals(117_997L, place.place(0, playing = true))
        now += 2_000

        assertEquals(0L, place.place(0, playing = true))
        assertFalse(place.isLoading)
    }

    @Test
    fun `giving up is told once, with the place asked for and the receiver's, and reaching it is not`() {
        val gaveUp = mutableListOf<Pair<Long, Long>>()
        val told = LoadingPlace("tv", { asked, receiver -> gaveUp += asked to receiver }) { now }
        told.begin(720_000, receiverMs = 0, because = "test")
        told.place(720_500, playing = true)
        assertEquals(emptyList<Pair<Long, Long>>(), gaveUp)

        told.begin(720_000, receiverMs = 0, because = "test")
        now += 121_000
        told.place(118_000, playing = true)
        told.place(119_000, playing = true)

        assertEquals(listOf(720_000L to 118_000L), gaveUp)
    }
}
