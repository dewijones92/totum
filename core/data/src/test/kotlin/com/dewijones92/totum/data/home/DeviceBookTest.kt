package com.dewijones92.totum.data.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceBookTest {

    private val facts = DeviceFacts(kind = DeviceFacts.TABLET, model = "Acme Tab 5", totum = "0.1.5", battery = 80)

    @Test
    fun `a device tells of itself and only its last word is kept`() {
        val book = DeviceBook()
            .hear(DeviceTold("a1", "own-a", facts.copy(homeAddress = "192.0.2.7")), nowMs = 10)
            .hear(DeviceTold("a1", "own-a", facts.copy(battery = 40)), nowMs = 20)

        assertEquals(listOf(KnownDevice("a1", "own-a", facts.copy(battery = 40), 20)), book.devices)
    }

    @Test
    fun `a new sign-in of a device takes the place of its old one, and a twin stays`() {
        val book = DeviceBook()
            .hear(DeviceTold("a1", "own-a", facts), nowMs = 10)
            .hear(DeviceTold("b2", "own-b", facts), nowMs = 20)
            .hear(DeviceTold("a2", "own-a", facts), nowMs = 30)

        assertEquals(listOf("b2", "a2"), book.devices.map { it.signIn })
    }

    @Test
    fun `devices without an own id are never taken for each other`() {
        val book = DeviceBook()
            .hear(DeviceTold("a1", "", facts), nowMs = 10)
            .hear(DeviceTold("b2", "", facts), nowMs = 20)

        assertEquals(listOf("a1", "b2"), book.devices.map { it.signIn })
    }

    @Test
    fun `nothing stays of a device that signed out`() {
        val book = DeviceBook().hear(DeviceTold("a1", "own-a", facts), nowMs = 10)

        assertEquals(DeviceBook(), book.forget("a1"))
    }

    @Test
    fun `who is not signed in any more is let go of after a day, and not on the word of an empty list`() {
        val day = 86_400_000L
        val book = DeviceBook()
            .hear(DeviceTold("a1", "own-a", facts), nowMs = 0)
            .hear(DeviceTold("b2", "own-b", facts), nowMs = 0)

        assertEquals(book, book.onlyOf(listOf("a1"), nowMs = day - 1))
        assertEquals(listOf("a1"), book.onlyOf(listOf("a1"), nowMs = day).devices.map { it.signIn })
        assertEquals(book, book.onlyOf(emptyList(), nowMs = 9 * day))
    }

    @Test
    fun `what is too long is cut and there is an end to how many`() {
        val long = "x".repeat(2_000)
        val one = DeviceBook().hear(DeviceTold("a1", long, DeviceFacts(model = long, playsOn = long)), nowMs = 1)
            .devices.single()
        listOf(one.own, one.facts.model, one.facts.playsOn).forEach { assertTrue(it.length < 100) }

        val full = (1..100L).fold(DeviceBook()) { book, n -> book.hear(DeviceTold("s$n", "o$n", facts), nowMs = n) }
        assertEquals(DeviceBook.MOST, full.devices.size)
        assertEquals("the one heard of last is among them", "s100", full.devices.last().signIn)
    }

    @Test
    fun `nothing private is in what a log would write`() {
        val known = KnownDevice(
            "a1",
            "own-a",
            facts.copy(homeAddress = "192.0.2.7", timeZone = "Atlantis/Port", country = "QQ", playsOn = "Den TV"),
            toldAtMs = 5,
        )

        listOf("192.0.2.7", "Atlantis", "QQ", "Den TV").forEach { assertFalse(it, it in "$known") }
    }
}
