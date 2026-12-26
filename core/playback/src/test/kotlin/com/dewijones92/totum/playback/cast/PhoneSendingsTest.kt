package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Why
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSendingsTest {

    private var clock = 1_000L
    private val waiting = ArrayDeque<() -> Unit>()
    private val told = mutableListOf<List<Sending>>()
    private val sendings = PhoneSendings(onMain = { waiting += it }, now = { clock }) { told += it }

    private val kitchen = Receiver("Kitchen", SendWay.DLNA)
    private val lounge = Receiver("Lounge", SendWay.AIRPLAY)

    private fun main() {
        while (waiting.isNotEmpty()) waiting.removeFirst()()
    }

    private fun Sending.state(kind: StepKind) = steps.first { it.kind == kind }.state

    @Test
    fun `the time it took to connect is kept, and what the device said about itself since`() {
        sendings.connecting(kitchen)
        clock += 1_200
        sendings.connected(kitchen.copy(model = "webOS TV"))
        main()

        val now = told.last().single()
        assertEquals(StepState.Done(1_200), now.state(StepKind.CONNECTED))
        assertTrue(now.state(StepKind.FOUND) is StepState.Done)
        assertEquals("webOS TV", now.to.model)
    }

    @Test
    fun `while another device is connected to, the one that plays is still the one told about`() {
        sendings.connected(kitchen)
        sendings.active!!.begin("film")
        main()

        sendings.connecting(lounge)
        main()
        assertEquals("Kitchen", told.last().single().to.name)

        sendings.didNotConnect(Why(Reason.DID_NOT_CONNECT))
        sendings.active!!.done(StepKind.PLAYING, "film")
        main()
        assertEquals("Kitchen", told.last().single().to.name)
        assertEquals(ComesFrom.PHONE, told.last().single().from)
    }

    @Test
    fun `the start of a connection that never came is not taken for another device's`() {
        sendings.connecting(kitchen)
        clock += 9_000

        sendings.connected(lounge)
        main()

        assertEquals(StepState.Done(), told.last().single().state(StepKind.CONNECTED))
        assertEquals("Lounge", told.last().single().to.name)
    }

    @Test
    fun `news that was still on its way when casting ended changes nothing any more`() {
        sendings.connected(kitchen)
        main()
        sendings.active!!.begin("film")

        sendings.ended()
        main()

        assertNull(sendings.active)
        assertEquals(emptyList<Sending>(), told.last())
    }

    @Test
    fun `why only the sound goes out is known to a device that is connected to later, and to the one that plays`() {
        sendings.onlySound(OnlySound("song", Reason.ON_MOBILE_DATA))
        sendings.connected(kitchen)
        sendings.active!!.begin("song")
        main()
        assertEquals(Part.LeftOut(Why(Reason.ON_MOBILE_DATA)), told.last().single().picture)

        sendings.onlySound(OnlySound("song", Reason.PICTURE_COULD_NOT_BE_LOADED))
        main()
        assertEquals(Part.LeftOut(Why(Reason.PICTURE_COULD_NOT_BE_LOADED)), told.last().single().picture)
    }
}
