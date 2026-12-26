package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.airplay.SrpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvPairingTest {
    private var now = 1_000_000L
    private var whyNot: TvRefusal? = null
    private val pins = ArrayDeque(listOf("111111", "222222", "333333", "444444"))
    private val memory = FakeMemory()
    private var shown: TvPairingShown? = null
    private val pairing = TvPairing({ TV_ID }, memory, { now }, { whyNot }, pins::removeFirst) { shown = it }

    private fun start(phone: String = "a") = pairing.start(phone, "Phone $phone")

    private fun offer(phone: String = "a") = (start(phone) as TvPairingAnswer.Offer).offer

    private fun type(pin: String, offer: TvPairingOffer = offer()): TvPairingAnswer {
        val proof = SrpClient(pin = pin).processChallenge(TvWire.bytes(offer.salt)!!, TvWire.bytes(offer.key)!!)
        return pairing.finish(offer.attempt, proof.clientPublicKey, proof.clientProof)
    }

    private fun TvPairingAnswer.no() = (this as TvPairingAnswer.No).no

    @Test
    fun `the right PIN pairs the phone and says so on the screen`() {
        val answer = type("111111")

        assertTrue(answer is TvPairingAnswer.Paired)
        assertEquals(listOf("a"), memory.phones().map { it.id })
        assertEquals(TvPairingShown.Paired("Phone a"), shown)
    }

    @Test
    fun `a wrong PIN keeps the same PIN on the screen, and the third takes it away and makes everybody wait`() {
        assertEquals(TvNo("WRONG_PIN", triesLeft = 2), type("999999").no())
        assertEquals(TvPairingShown.Pin("111111", "Phone a"), shown)
        assertEquals(TvNo("WRONG_PIN", triesLeft = 1), type("999999").no())
        assertEquals(TvNo("WRONG_PIN", waitS = 30), type("999999").no())
        assertEquals(TvPairingShown.TooManyTries("Phone a", 30), shown)
        assertEquals(TvNo("WAIT", waitS = 30), start("b").no())

        now += 30_000
        offer("b")

        assertEquals(TvPairingShown.Pin("222222", "Phone b"), shown)
    }

    @Test
    fun `wrong tries outlive the PIN they were made on, a refusal with Back, and a change of phone`() {
        type("999999")
        now += TvPairing.PIN_LASTS_MS
        pairing.tick()
        assertEquals(TvNo("WRONG_PIN", triesLeft = 1), type("999999").no())
        pairing.cancel()

        assertEquals(TvNo("WRONG_PIN", waitS = 30), type("999999", offer("b")).no())
    }

    @Test
    fun `a pairing that succeeds, or a wait that was served, gives all three tries back`() {
        repeat(2) { type("999999") }
        type("111111")
        assertEquals(2, type("999999").no().triesLeft)
        repeat(2) { type("999999") }
        now += 30_000

        assertEquals(2, type("999999").no().triesLeft)
    }

    @Test
    fun `the wait doubles each time the tries run out`() {
        repeat(3) { type("999999") }
        now += 30_000
        repeat(2) { type("999999") }

        assertEquals(60, type("999999").no().waitS)
    }

    @Test
    fun `one offer takes one PIN, so the right one after a wrong one needs a new offer`() {
        val offer = offer()
        type("999999", offer)

        assertEquals("TOO_LATE", type("111111", offer).no().why)
        assertTrue(memory.phones().isEmpty())
    }

    @Test
    fun `another phone waits while one is pairing, and nobody pairs while something plays`() {
        start("a")
        assertEquals("BUSY", start("b").no().why)

        pairing.cancel()
        whyNot = TvRefusal.BUSY

        assertEquals("BUSY", start("b").no().why)
    }

    @Test
    fun `a PIN leaves the screen after two minutes and is worth nothing then`() {
        val offer = offer()
        now += TvPairing.PIN_LASTS_MS
        pairing.tick()

        assertNull(shown)
        assertEquals("TOO_LATE", type("111111", offer).no().why)
    }
}
