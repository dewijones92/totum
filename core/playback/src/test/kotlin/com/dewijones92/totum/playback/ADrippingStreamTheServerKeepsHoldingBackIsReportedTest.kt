package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ADrippingStreamTheServerKeepsHoldingBackIsReportedTest {

    private var clock = 0L
    private val watch = DripWatch(RangeSpeeds(), now = { clock })

    private fun dripFor(ms: Long, kb: Int) {
        watch.reading { clock += ms }
        watch.served(kb * 1024)
    }

    @Test
    fun `a range that still drips after both re-asks is the server holding the stream back`() {
        watch.rangeOpened(fresh = true)
        dripFor(3_000, 60)
        assertNotNull(watch.drip())
        watch.rangeOpened(fresh = false)
        dripFor(3_000, 60)
        assertNotNull(watch.drip())
        watch.rangeOpened(fresh = false)
        dripFor(3_000, 60)
        assertNull("the re-asks are spent, so nothing is asked for again", watch.drip())

        val throttled = watch.throttled()

        assertNotNull("report 20261211T190737: every re-asked range of the TV client's URL dripped again", throttled)
        assertEquals(2, throttled?.reask)
    }

    @Test
    fun `a throttle is said once per range`() {
        watch.rangeOpened(fresh = true)
        repeat(2) {
            dripFor(3_000, 60)
            watch.drip()
            watch.rangeOpened(fresh = false)
        }
        dripFor(3_000, 60)

        assertNotNull(watch.throttled())
        assertNull(watch.throttled())
    }

    @Test
    fun `a range that is only being re-asked is not yet a throttle`() {
        watch.rangeOpened(fresh = true)
        dripFor(3_000, 60)
        assertNotNull(watch.drip())

        assertNull("one slow range is a drip, not proof about the stream", watch.throttled())
    }

    @Test
    fun `a re-asked range that comes back at speed clears the suspicion`() {
        watch.rangeOpened(fresh = true)
        repeat(2) {
            dripFor(3_000, 60)
            watch.drip()
            watch.rangeOpened(fresh = false)
        }
        dripFor(3_000, 3 * 1024)

        assertNull(watch.throttled())
    }
}
