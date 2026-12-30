package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.playback.cast.control.runSuspend
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AVisitedTvForgetsTest {
    private val home = TvBesideAPhone()
    private val controls = mutableListOf<TotumTvControl>()

    @After
    fun close() {
        controls.forEach(TotumTvControl::release)
        home.close()
    }

    private fun comes(): TotumTvControl = home.control().also {
        controls += it
        assertTrue(it.whyUnreachable, runSuspend { it.reachable() })
    }

    private fun plays(): TotumTvControl = comes().also { control ->
        control.load("http://203.0.113.9:1234/c/a-token/manifest.mpd", "application/dash+xml", "A song", 0, false)
        eventually("the TV has it") { home.player.lastLoad != null }
    }

    private fun waits() = eventually("the TV waits") { home.face is TvFace.Waiting }

    private val known get() = home.memory.phones().map { it.id }

    private fun assertNothingIsLeft() {
        waits()
        assertEquals(emptyList<String>(), known)
        assertEquals(TvFace.Waiting("A test TV"), home.face)
        assertEquals("stop", home.player.told.last())
    }

    @Test
    fun `a visit ends after 24 hours while it still plays, and both sides forget it`() {
        home.pair(StayChoice.VISIT)
        val secret = home.paired.secretFor(TV_ID)!!
        plays()

        repeat(4) { home.hoursGoBy(5.0) }
        assertTrue("20 hours, all of them in use", home.face is TvFace.Playing)
        home.hoursGoBy(4.1)

        assertNothingIsLeft()
        eventually("the phone hears goodbye") { home.phone.link.screen(TV_ID)!!.byeAtMs != 0L }
        assertNull("the phone forgets it too", home.paired.secretFor(TV_ID))
        val again = TvCalls("127.0.0.1", home.tvPort).invite(home.paired.phoneId, secret, home.phonePort) {}
        assertEquals("the old key is worth nothing", TvAnswer.No(TvRefusal.NOT_PAIRED), again)
    }

    @Test
    fun `a visit that is not used for 6 hours is over`() {
        home.pair(StayChoice.VISIT)
        comes().release()
        waits()

        home.hoursGoBy(5.9)
        assertEquals(listOf("phone-1"), known)
        home.hoursGoBy(0.2)

        assertNothingIsLeft()
    }

    @Test
    fun `a phone that is only connected does not keep a visit from being quiet, and pressing something does`() {
        home.pair(StayChoice.VISIT)
        val control = plays()
        control.pause(true)
        eventually("the TV pauses") { home.player.told.lastOrNull() == "pause" }
        home.hoursGoBy(0.0)
        home.hoursGoBy(3.0)
        control.seek(60_000)
        eventually("the TV jumps") { home.player.told.lastOrNull() == "seek 60000" }
        home.hoursGoBy(0.0)

        home.hoursGoBy(5.9)
        assertEquals("the jump was use, with nothing playing", listOf("phone-1"), known)
        home.hoursGoBy(0.2)
        assertNothingIsLeft()
    }

    @Test
    fun `the 6 quiet hours begin when the phone lets go, also after a few minutes of play`() {
        home.pair(StayChoice.VISIT)
        val control = plays()
        home.hoursGoBy(0.15)
        control.release()
        waits()

        home.isOffFor(hours = 5.95)
        assertEquals("written down, so a TV that was off knows it too", listOf("phone-1"), known)
        home.hoursGoBy(0.1)
        assertNothingIsLeft()
    }

    @Test
    fun `calling again keeps a visit from being quiet, and never makes it longer than 24 hours`() {
        home.pair(StayChoice.VISIT)
        repeat(4) {
            comes().release()
            waits()
            home.hoursGoBy(5.0)
        }
        assertEquals(listOf("phone-1"), known)
        comes().release()
        waits()

        home.hoursGoBy(4.1)

        assertNothingIsLeft()
    }

    @Test
    fun `one's own TV, and one that nobody was asked about, never forget by themselves`() {
        listOf(StayChoice.MINE, null).forEach { choice ->
            home.pair(choice)
            home.hoursGoBy(HOURS_OF_A_YEAR)

            assertEquals("$choice", listOf("phone-1"), known)
            assertNotNull("$choice", home.paired.secretFor(TV_ID))
            comes().release()
            waits()
        }
    }

    @Test
    fun `a TV that was paired before the question becomes a visit with the next call after the answer`() {
        home.pair()
        home.hoursGoBy(HOURS_OF_A_YEAR)
        home.paired.answer(TV_ID, StayChoice.VISIT)
        assertNull("the TV has not heard it yet", home.memory.phones().single().visit)

        comes().release()
        waits()
        assertNotNull(home.memory.phones().single().visit)
        home.hoursGoBy(6.1)

        assertNothingIsLeft()
    }

    @Test
    fun `just visiting, said while the TV is off, waits for the TV and only then begins`() {
        home.pair()
        home.paired.answer(TV_ID, StayChoice.VISIT)
        home.isOffFor(hours = 25.0) { assertFalse(runSuspend { home.control().reachable() }) }

        assertNotNull("the phone can still tell it", home.paired.secretFor(TV_ID))
        assertNull("no visit has begun, so no end is named", home.paired.stayOf(TV_ID))
        assertNull(home.memory.phones().single().visit)
        comes().release()
        waits()

        assertNotNull(home.memory.phones().single().visit)
        assertTrue(home.paired.stayOf(TV_ID) is TvStay.Visit)
        home.hoursGoBy(6.1)
        assertNothingIsLeft()
    }

    @Test
    fun `my TV, said while a visited TV is off, is heard with the next call`() {
        home.pair(StayChoice.VISIT)
        home.paired.answer(TV_ID, StayChoice.MINE)
        home.isOffFor(hours = 5.0)
        assertTrue("the TV still takes it for a visit", home.paired.stayOf(TV_ID) is TvStay.Visit)
        comes().release()
        waits()
        assertEquals(TvStay.Mine, home.paired.stayOf(TV_ID))

        home.hoursGoBy(HOURS_OF_A_YEAR)

        assertEquals(listOf("phone-1"), known)
    }

    @Test
    fun `a TV that was off when the visit ended forgets it as it starts`() {
        home.pair(StayChoice.VISIT)

        home.isOffFor(hours = 7.0)

        assertEquals(emptyList<String>(), known)
        assertEquals(TvFace.Waiting("A test TV"), home.face)
    }

    @Test
    fun `a TV that does not know the time yet is not forgotten by the phone`() {
        home.pair(StayChoice.VISIT)
        val phone = home.memory.phones().single()
        val began = phone.visit!!.beganMs
        home.memory.keep(phone.with(TvVisit(began + 2 * TvVisit.CLOCK_MAY_BE_OFF_MS)))

        val control = home.control()
        assertFalse(runSuspend { control.reachable() })
        assertTrue(control.whyUnreachable, "the date and time on the TV are wrong" in control.whyUnreachable.orEmpty())
        assertNotNull(home.paired.secretFor(TV_ID))

        home.memory.keep(phone)
        comes()
    }

    @Test
    fun `forgetting everything stops what plays and leaves no phone`() {
        home.pair(StayChoice.MINE)
        plays()

        home.receiver.forgetEverything()

        assertNothingIsLeft()
    }

    @Test
    fun `the log says which phone is forgotten by letters of its id, and its name no more`() {
        home.pair(StayChoice.VISIT)
        plays()
        Breadcrumbs.clear()

        home.hoursGoBy(24.1)
        waits()

        val said = Breadcrumbs.snapshot().filter { it.tag == "tv-receiver" }.map { it.message }
        assertTrue("$said", said.any { "the visit of phone phone-1 is over" in it })
        assertTrue("$said", said.any { "the link to phone phone-1 is over" in it })
        assertEquals(emptyList<String>(), said.filter { home.paired.phoneName in it })
    }

    @Test
    fun `forgetting another phone leaves the one that plays alone`() {
        home.pair(StayChoice.MINE)
        home.memory.keep(PairedPhone("phone-2", "Another phone", "another secret"))
        plays()

        home.receiver.forget("phone-2")

        assertEquals(listOf("phone-1"), known)
        assertTrue(home.face is TvFace.Playing)
    }

    private companion object {
        const val HOURS_OF_A_YEAR = 8_760.0
    }
}
