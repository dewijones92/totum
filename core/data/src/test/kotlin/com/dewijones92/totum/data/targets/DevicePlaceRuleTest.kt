package com.dewijones92.totum.data.targets

import com.dewijones92.totum.domain.PlayState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DevicePlaceRuleTest {

    private val now = 1_700_000_000_000L
    private val minute = 60_000L

    private fun at(ms: Long) = PlayState.InProgress(ms, 60 * minute)

    private fun decide(
        device: PlayState = at(40 * minute),
        deviceAgo: Long? = minute,
        phone: PlayState = at(12 * minute),
        phoneAgo: Long? = 30 * minute,
        sentWith: PlayState? = at(12 * minute),
        resetAgo: Long? = null,
        inThePlayer: Boolean = false,
        fromBefore: Boolean = false,
        sentAgain: Boolean = false,
        untold: Boolean = false,
    ) = DevicePlaceRule.decide(
        PlaceQuestion(
            device,
            deviceAgo?.let { now - it },
            PhonePlace(phone, phoneAgo?.let { now - it }),
            sentWith,
            resetAgo?.let { now - it },
            now,
            inThePlayer,
            fromBefore,
            sentAgain,
            untold,
        ),
    )

    private fun takes(verdict: PlaceVerdict) = assertTrue("$verdict", verdict is PlaceVerdict.Take)

    private fun keeps(verdict: PlaceVerdict) = assertTrue("$verdict", verdict is PlaceVerdict.Keep)

    @Test
    fun `when only the device moved it wins, and no clock is asked`() {
        takes(decide())
        takes(decide(deviceAgo = null))
        takes(decide(phoneAgo = -5_000_000))
        takes(decide(phoneAgo = null, phone = PlayState.Unplayed, sentWith = PlayState.Unplayed))
        takes(decide(phoneAgo = null, phone = PlayState.Unplayed, sentWith = null))
        takes(decide(device = at(3 * minute)))
        takes(decide(device = PlayState.Played))
    }

    @Test
    fun `when both moved the newer wins, further on or further back`() {
        val moved = at(20 * minute)

        takes(decide(phone = moved, phoneAgo = 2 * minute, deviceAgo = minute))
        takes(decide(phone = moved, phoneAgo = 2 * minute, deviceAgo = minute, device = at(minute)))
        keeps(decide(phone = moved, phoneAgo = minute, deviceAgo = 2 * minute))
        keeps(decide(phone = PlayState.Played, phoneAgo = minute, deviceAgo = 2 * minute))
        keeps(decide(phone = moved, phoneAgo = minute, deviceAgo = minute))
    }

    @Test
    fun `when both moved and a clock cannot be believed the phone's place stays`() {
        val moved = at(20 * minute)

        keeps(decide(phone = moved, deviceAgo = null))
        keeps(decide(phone = moved, phoneAgo = null))
        keeps(decide(phone = moved, phoneAgo = -minute, deviceAgo = -2 * minute))
    }

    @Test
    fun `marked as not played after the device's place, it stays not played, and a later place comes`() {
        val reset = { deviceAgo: Long ->
            decide(phone = PlayState.Unplayed, phoneAgo = null, resetAgo = 10 * minute, deviceAgo = deviceAgo)
        }
        keeps(reset(20 * minute))
        takes(reset(minute))
        keeps(
            decide(
                phone = PlayState.Unplayed,
                phoneAgo = null,
                sentWith = PlayState.Unplayed,
                resetAgo = 10 * minute,
                deviceAgo = 20 * minute,
            ),
        )
    }

    @Test
    fun `a place from before it was sent again is judged by its age, not by what the phone sent since`() {
        keeps(decide(sentAgain = true, phoneAgo = minute, deviceAgo = 2 * minute))
        takes(decide(sentAgain = true, phoneAgo = 2 * minute, deviceAgo = minute))
    }

    @Test
    fun `a device that was not told the phone's place wins only once it is past it`() {
        keeps(decide(untold = true, device = at(minute)))
        keeps(decide(untold = true, device = at(minute), phone = at(20 * minute), phoneAgo = 2 * minute))
        takes(decide(untold = true, device = at(40 * minute)))
        takes(decide(untold = true, device = PlayState.Played))
        takes(decide(untold = true, device = at(minute), phone = PlayState.Unplayed, sentWith = PlayState.Unplayed))
        takes(decide(untold = false, device = at(minute)))
    }

    @Test
    fun `an item in the phone's player waits, and a place from before this feature never moves anything`() {
        assertTrue(decide(inThePlayer = true) is PlaceVerdict.Wait)
        keeps(decide(fromBefore = true))
    }

    @Test
    fun `within five seconds nothing happens`() {
        assertTrue(decide(device = at(12 * minute + 4_999)) is PlaceVerdict.Same)
        assertTrue(decide(device = PlayState.Played, phone = PlayState.Played) is PlaceVerdict.Same)
        assertFalse(DevicePlaceRule.samePlace(at(0), at(5_000)))
        assertFalse(DevicePlaceRule.samePlace(PlayState.Unplayed, at(0)))
    }

    private fun place(atMs: Long) = DevicePlace(1, "a", "🔈 Bar", 40 * minute, 60 * minute, atMs = atMs)

    @Test
    fun `the phone counts back from its own clock, however wrong the Pi's is`() {
        val year = 365L * 24 * 60 * minute
        listOf(0L, year, -year).forEach { wrong ->
            val answer = DevicePlacesAnswer("e", 1, now + wrong)

            assertEquals(now - minute, answer.phoneTimeOf(place(now + wrong - minute), now))
        }
    }

    @Test
    fun `an age that cannot be is not known`() {
        val answer = DevicePlacesAnswer("e", 1, now)

        assertNull("the Pi's clock went back in between", answer.phoneTimeOf(place(now + 1), now))
        assertNull("it went a year on", answer.phoneTimeOf(place(now - 365L * 24 * 60 * minute), now))
    }
}
