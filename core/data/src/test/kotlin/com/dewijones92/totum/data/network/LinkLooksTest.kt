package com.dewijones92.totum.data.network

import com.dewijones92.totum.common.Vitals
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class LinkLooksTest {

    private val wifi = LinkObservation(online = true, metered = false, downstreamKbps = 90_000)
    private val mobile = LinkObservation(online = true, metered = true, downstreamKbps = 4_000)

    @Before
    @After
    fun noCountsLeftOver() = Vitals.clear()

    @Test
    fun `one look asks once which network it is and once about that network`() {
        var asked = 0
        val described = mutableListOf<String>()

        val seen = lookAtTheLink({ "wifi".also { asked++ } }) { network ->
            described += network
            wifi
        }

        assertEquals(wifi, seen)
        assertEquals(1, asked)
        assertEquals(listOf("wifi"), described)
    }

    @Test
    fun `a network that goes between the two calls is no connection, not half of one`() {
        val up = mutableMapOf("wifi" to wifi)

        val seen = lookAtTheLink({ "wifi".also { up.remove(it) } }) { up[it] }

        assertEquals(LinkObservation(online = false, metered = true, downstreamKbps = null), seen)
    }

    @Test
    fun `a change of network between the two calls still gives an answer about one network`() {
        val up = mapOf("wifi" to wifi, "mobile" to mobile)
        var active = "wifi"

        val seen = lookAtTheLink({ active.also { active = "mobile" } }) { up[it] }
        val next = lookAtTheLink({ active }) { up[it] }

        assertEquals(wifi, seen)
        assertEquals(mobile, next)
    }

    @Test
    fun `no network at all is offline and metered, with no speed`() {
        assertEquals(LinkObservation.NO_LINK, lookAtTheLink<String>({ null }) { wifi })
    }

    @Test
    fun `a report says how many looks there were and how many that is an hour`() {
        assertEquals("📶 0 looks in 0 min, 0 an hour", linkLooksSoFar(aliveMs = 0))

        repeat(90) { lookAtTheLink({ "wifi" }) { wifi } }

        assertEquals("📶 90 looks in 30 min, 180 an hour", linkLooksSoFar(aliveMs = 30 * 60_000L))
    }
}
