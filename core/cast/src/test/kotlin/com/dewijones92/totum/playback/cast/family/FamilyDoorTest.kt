package com.dewijones92.totum.playback.cast.family

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.tv.PairedPhone
import com.dewijones92.totum.playback.cast.tv.StayChoice
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls
import com.dewijones92.totum.playback.cast.tv.TvMemory
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import com.dewijones92.totum.playback.cast.tv.TvRefusal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FamilyDoorTest {
    private val kept = mutableListOf<PairedPhone>()
    private val memory = object : TvMemory {
        override fun phones(): List<PairedPhone> = kept

        override fun keep(phone: PairedPhone) {
            kept += phone
        }

        override fun renew(phone: PairedPhone) = Unit

        override fun forget(phoneId: String) {
            kept.removeAll { it.id == phoneId }
        }
    }
    private val shown = mutableListOf<TvPairingShown?>()
    private val door = FamilyDoor({ "tablet" }, { "Example Tablet" }, memory, { 0L }) { shown += it }
    private val lines = mutableListOf<String>()
    private val sinkBefore = Diag.sink

    @Before
    fun listen() {
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
    }

    @After
    fun stop() {
        Diag.sink = sinkBefore
    }

    private fun calls(id: String) = FamilyDoor.callsTo("tablet") { door.reply(id, it) }

    private fun asks(id: String): TvAnswer<TvCalls.PinAsked> = calls(id).startPairing(id, "Somebody's $id")

    private fun types(id: String, asked: TvAnswer<TvCalls.PinAsked>, wrong: Boolean = false): TvAnswer<String> {
        val pin = shown.filterIsInstance<TvPairingShown.Pin>().last().pin
        val other = if (pin == "000000") "000001" else "000000"
        return calls(id).finishPairing((asked as TvAnswer.Yes).value, id, if (wrong) other else pin)
    }

    private fun why(answer: TvAnswer<*>) = (answer as TvAnswer.No).why

    @Test
    fun `once a phone has agreed no other can ask, until it is opened again`() {
        door.open()
        assertTrue(types("phone-1", asks("phone-1")) is TvAnswer.Yes)
        assertFalse(door.isOpen)
        assertTrue("it is still said who agreed", shown.last() is TvPairingShown.Paired)

        assertEquals(TvRefusal.NOT_ON_SCREEN, why(asks("phone-2")))
        assertEquals(listOf("phone-1"), kept.map { it.id })

        door.open()
        assertTrue(asks("phone-2") is TvAnswer.Yes)
    }

    @Test
    fun `whoever agrees stays, also when it says that it is only a visit`() {
        door.open()
        val asked = (asks("phone-1") as TvAnswer.Yes).value
        val pin = shown.filterIsInstance<TvPairingShown.Pin>().last().pin

        assertTrue(calls("phone-1").finishPairing(asked, "phone-1", pin, StayChoice.VISIT) is TvAnswer.Yes)
        assertEquals(listOf(null), kept.map { it.visit })
    }

    @Test
    fun `a wrong number leaves it open for the next try`() {
        door.open()
        assertEquals(TvRefusal.WRONG_PIN, why(types("phone-1", asks("phone-1"), wrong = true)))

        assertTrue(door.isOpen)
        assertTrue(types("phone-1", asks("phone-1")) is TvAnswer.Yes)
    }

    @Test
    fun `whoever asks is in the log by an id, and never by a name`() {
        door.open()
        val asked = asks("phone-1")
        assertEquals(TvRefusal.BUSY, why(asks("phone-2")))
        types("phone-1", asked, wrong = true)
        types("phone-1", asks("phone-1"))

        listOf("phone-1", "phone-2").forEach { id -> assertTrue("$id in $lines", lines.any { id in it }) }
        assertTrue("$lines", lines.none { "Somebody" in it })
    }
}
