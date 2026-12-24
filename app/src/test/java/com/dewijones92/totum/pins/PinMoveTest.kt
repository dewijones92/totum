package com.dewijones92.totum.pins

import org.junit.Assert.assertEquals
import org.junit.Test

class PinMoveTest {

    private fun radio(n: Int) = Pin.Radio(null, "RD$n", "Radio $n", null)

    private fun key(n: Int) = radio(n).key

    private fun PinStore.order(): List<Int> = pins.value.map { it.title.removePrefix("Radio ").toInt() }

    private class SavingStore(pins: List<Pin>) : InMemoryPinStore(pins) {
        val written = mutableListOf<String>()

        override fun saved(pins: List<Pin>) {
            written += PinCodec.encode(pins)
        }
    }

    @Test
    fun `a pin takes the place of another, forwards and backwards`() {
        val store = InMemoryPinStore((1..4).map(::radio))

        store.move(key(1), toPlaceOf = key(3))
        assertEquals(listOf(2, 3, 1, 4), store.order())

        store.move(key(4), toPlaceOf = key(2))
        assertEquals(listOf(4, 2, 3, 1), store.order())
    }

    @Test
    fun `a pin added while another is being dragged is kept, in front`() {
        val store = InMemoryPinStore((1..3).map(::radio))

        store.move(key(3), toPlaceOf = key(2))
        store.pin(radio(9))
        store.move(key(3), toPlaceOf = key(1))

        assertEquals(listOf(3, 1, 2, 9), store.order())
    }

    @Test
    fun `a pin removed while another is being dragged stays removed`() {
        val store = InMemoryPinStore((1..4).map(::radio))

        store.move(key(4), toPlaceOf = key(3))
        store.unpin(key(2))
        store.move(key(4), toPlaceOf = key(2))
        assertEquals("over a pin that is gone, nothing moves", listOf(1, 4, 3), store.order())

        store.move(key(4), toPlaceOf = key(1))
        assertEquals(listOf(4, 1, 3), store.order())
    }

    @Test
    fun `dragging a pin that was just unpinned does not bring it back`() {
        val store = InMemoryPinStore((1..3).map(::radio))
        store.unpin(key(2))

        store.move(key(2), toPlaceOf = key(1))

        assertEquals(listOf(1, 3), store.order())
    }

    @Test
    fun `every move is written down, in the new order`() {
        val store = SavingStore((1..3).map(::radio))

        store.move(key(3), toPlaceOf = key(1))

        assertEquals(1, store.written.size)
        assertEquals(store.pins.value, PinCodec.decode(store.written.single()))
        assertEquals(listOf(3, 1, 2), InMemoryPinStore(PinCodec.decode(store.written.single())).order())
    }

    @Test
    fun `the app icon's shortcut is whichever pin was moved to the front`() {
        val store = InMemoryPinStore((1..3).map(::radio))
        assertEquals(listOf(key(3)), appIconShortcuts(store.pins.value, emptyList(), room = 1).map { it.key })

        store.move(key(1), toPlaceOf = key(3))

        assertEquals(listOf(key(1)), appIconShortcuts(store.pins.value, emptyList(), room = 1).map { it.key })
    }

    @Test
    fun `a new pin still goes to the front after a rearrange`() {
        val store = InMemoryPinStore((1..3).map(::radio))
        store.move(key(1), toPlaceOf = key(3))

        store.pin(radio(4))

        assertEquals(4, store.order().last())
    }
}
