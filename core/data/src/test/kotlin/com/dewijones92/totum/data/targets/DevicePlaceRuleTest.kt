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

    private fun note(state: PlayState, movedBefore: Boolean? = false) = SentNote(state, movedBefore)

    private fun decide(
        device: PlayState = at(40 * minute),
        deviceAgo: Long? = minute,
        phone: PlayState = at(12 * minute),
        phoneAgo: Long? = 30 * minute,
        sent: SentNote? = note(at(12 * minute)),
        resetAgo: Long? = null,
        begun: Begun = Begun.TOLD,
        waiting: PlayState? = null,
        inThePlayer: Boolean = false,
        fromBefore: Boolean = false,
        sentAgain: Boolean = false,
        wentOn: WentOn? = wentOn(12 * minute, ago = 60 * minute),
    ) = DevicePlaceRule.decide(
        PlaceQuestion(
            device,
            deviceAgo?.let { now - it },
            PhonePlace(phone, phoneAgo?.let { now - it }),
            sent,
            resetAgo?.let { now - it },
            now,
            begun,
            waiting,
            inThePlayer,
            fromBefore,
            sentAgain,
            wentOn,
        ),
    )

    private fun wentOn(from: Long, ago: Long?) = WentOn(from, ago?.let { now - it })

    private fun takes(verdict: PlaceVerdict) = assertTrue("$verdict", verdict is PlaceVerdict.Take)

    private fun keeps(verdict: PlaceVerdict) = assertTrue("$verdict", verdict is PlaceVerdict.Keep)

    private fun startedOver(verdict: PlaceVerdict) = assertTrue("$verdict", verdict is PlaceVerdict.StartedOver)

    private fun waits(verdict: PlaceVerdict) = assertTrue("$verdict", verdict is PlaceVerdict.Wait)

    private val notTold = listOf(Begun.CHOSEN, Begun.LATER)

    @Test
    fun `row 1, within five seconds nothing happens`() {
        assertTrue(decide(device = at(12 * minute + 4_999)) is PlaceVerdict.Same)
        assertTrue(decide(device = PlayState.Played, phone = PlayState.Played) is PlaceVerdict.Same)
        assertFalse(DevicePlaceRule.samePlace(at(0), at(5_000)))
        assertFalse(DevicePlaceRule.samePlace(PlayState.Unplayed, at(0)))
    }

    @Test
    fun `row 2, a place from before this phone first asked never moves anything`() {
        keeps(decide(fromBefore = true))
        keeps(decide(fromBefore = true, inThePlayer = true))
    }

    @Test
    fun `row 3, a device that began the item at its start wins only once it is past the phone's place`() {
        notTold.forEach { begun ->
            startedOver(decide(begun = begun, device = at(minute)))
            startedOver(decide(begun = begun, device = at(minute), phone = at(20 * minute), phoneAgo = 2 * minute))
            startedOver(decide(begun = begun, device = at(minute), inThePlayer = true))
            takes(decide(begun = begun, device = at(40 * minute)))
            takes(decide(begun = begun, device = PlayState.Played))
            val never = PlayState.Unplayed
            takes(decide(begun = begun, device = at(minute), phone = never, sent = note(never)))
        }
        takes(decide(begun = Begun.TOLD, device = at(minute)))
    }

    @Test
    fun `row 4, a later item of a queue does not take the mark of one heard to its end`() {
        val heard = PlayState.Played

        startedOver(decide(begun = Begun.LATER, device = at(minute), phone = heard, sent = note(heard)))
        startedOver(decide(begun = Begun.LATER, device = at(40 * minute), phone = heard, phoneAgo = 2 * minute))
    }

    @Test
    fun `row 6, a device that began at the start does not push out a place that waits further on`() {
        notTold.forEach { begun ->
            val ahead = at(20 * minute)
            startedOver(decide(begun = begun, device = ahead, waiting = at(40 * minute), inThePlayer = true))
            startedOver(decide(begun = begun, device = ahead, waiting = at(40 * minute)))
            waits(decide(begun = begun, device = ahead, waiting = at(15 * minute), inThePlayer = true))
        }
        waits(decide(begun = Begun.TOLD, device = at(20 * minute), waiting = at(40 * minute), inThePlayer = true))
    }

    @Test
    fun `row 7, an item in the phone's player waits`() {
        waits(decide(inThePlayer = true))
        waits(decide(inThePlayer = true, phone = at(20 * minute)))
    }

    @Test
    fun `row 8, when only the device moved it wins, and no clock is asked`() {
        takes(decide())
        takes(decide(deviceAgo = null))
        takes(decide(phoneAgo = -5_000_000))
        takes(decide(phoneAgo = null, phone = PlayState.Unplayed, sent = note(PlayState.Unplayed)))
        takes(decide(device = at(3 * minute)))
        takes(decide(device = PlayState.Played))
    }

    @Test
    fun `row 8, one heard to its end and chosen again is in progress again`() {
        val heard = PlayState.Played

        takes(decide(begun = Begun.CHOSEN, device = at(10 * minute), phone = heard, sent = note(heard)))
    }

    @Test
    fun `row 9, a row older than the last send still wins when the phone never moved`() {
        takes(decide(sentAgain = true, phoneAgo = minute, deviceAgo = 2 * minute))
        takes(decide(sentAgain = true, deviceAgo = null))
    }

    @Test
    fun `row 10, a row older than the last send is judged by its age when the phone had moved`() {
        listOf(true, null).forEach { moved ->
            val sent = note(at(12 * minute), movedBefore = moved)
            keeps(decide(sentAgain = true, sent = sent, phoneAgo = minute, deviceAgo = 2 * minute))
            takes(decide(sentAgain = true, sent = sent, phoneAgo = 2 * minute, deviceAgo = minute))
            takes(decide(sentAgain = false, sent = sent, phoneAgo = minute, deviceAgo = 2 * minute))
        }
    }

    @Test
    fun `row 10, when both moved the newer wins, further on or further back`() {
        val moved = at(20 * minute)

        takes(decide(phone = moved, phoneAgo = 2 * minute, deviceAgo = minute))
        takes(decide(phone = moved, phoneAgo = 2 * minute, deviceAgo = minute, device = at(minute)))
        keeps(decide(phone = moved, phoneAgo = minute, deviceAgo = 2 * minute))
        keeps(decide(phone = PlayState.Played, phoneAgo = minute, deviceAgo = 2 * minute))
        keeps(decide(phone = moved, phoneAgo = minute, deviceAgo = minute))
    }

    @Test
    fun `row 10, one chosen while it was new and then heard to its end on the phone goes to the newer`() {
        val asked = { phoneAgo: Long, deviceAgo: Long ->
            decide(
                begun = Begun.CHOSEN,
                device = at(10 * minute),
                deviceAgo = deviceAgo,
                phone = PlayState.Played,
                phoneAgo = phoneAgo,
                sent = note(PlayState.Unplayed),
            )
        }

        keeps(asked(minute, 2 * minute))
        takes(asked(2 * minute, minute))
    }

    @Test
    fun `row 10, when both moved and a clock cannot be believed the phone's place stays`() {
        val moved = at(20 * minute)

        keeps(decide(phone = moved, deviceAgo = null))
        keeps(decide(phone = moved, phoneAgo = null))
        keeps(decide(phone = moved, phoneAgo = -minute, deviceAgo = -2 * minute))
    }

    @Test
    fun `row 10, marked as not played after the device's place, it stays not played, and a later place comes`() {
        val reset = { deviceAgo: Long ->
            decide(phone = PlayState.Unplayed, phoneAgo = null, resetAgo = 10 * minute, deviceAgo = deviceAgo)
        }
        keeps(reset(20 * minute))
        takes(reset(minute))
        keeps(
            decide(
                phone = PlayState.Unplayed,
                phoneAgo = null,
                sent = note(PlayState.Unplayed),
                resetAgo = 10 * minute,
                deviceAgo = 20 * minute,
            ),
        )
    }

    private fun afterThePhoneWentOn(
        device: PlayState = at(14 * minute),
        phone: PlayState = at(30 * minute),
        phoneAgo: Long? = 120 * minute,
        wentOn: WentOn? = wentOn(12 * minute, ago = 10 * minute),
        sent: SentNote? = note(at(12 * minute)),
        inThePlayer: Boolean = false,
    ) = decide(
        device = device,
        phone = phone,
        phoneAgo = phoneAgo,
        wentOn = wentOn,
        sent = sent,
        inThePlayer = inThePlayer,
    )

    @Test
    fun `row 10, a device that began at a place the phone had passed by then leaves the phone's place`() {
        keeps(afterThePhoneWentOn())
        keeps(afterThePhoneWentOn(phone = PlayState.Played))
        keeps(afterThePhoneWentOn(sent = null))
        keeps(afterThePhoneWentOn(inThePlayer = true))
    }

    @Test
    fun `row 10, one paused at 13 minutes, passed by the phone at 30 and gone on to 15 leaves the phone's place`() {
        val goneOn = wentOn(13 * minute, ago = 2 * minute)

        keeps(afterThePhoneWentOn(device = at(15 * minute), wentOn = goneOn))
    }

    @Test
    fun `row 10, a device past the phone or at its end wins, whatever place it went on from`() {
        takes(afterThePhoneWentOn(device = at(31 * minute)))
        takes(afterThePhoneWentOn(device = PlayState.Played))
    }

    @Test
    fun `row 10, wound back on the device while it plays, after the phone was last saved, the device wins`() {
        takes(afterThePhoneWentOn(phoneAgo = 5 * minute))
        takes(afterThePhoneWentOn(device = at(20 * minute), wentOn = wentOn(40 * minute, ago = 10 * minute)))
    }

    @Test
    fun `row 10, when it cannot be known which was first the phone's place stays, unless the device is past it`() {
        listOf(null, wentOn(12 * minute, ago = null)).forEach { unknown ->
            keeps(afterThePhoneWentOn(phoneAgo = 5 * minute, wentOn = unknown))
            takes(afterThePhoneWentOn(phoneAgo = 5 * minute, wentOn = unknown, device = at(31 * minute)))
        }
        keeps(afterThePhoneWentOn(phoneAgo = null))
    }

    @Test
    fun `row 8, a pause in which the phone did not move changes nothing, a phone call for one`() {
        val afterTheCall = wentOn(13 * minute, ago = minute)

        takes(decide(device = at(10 * minute), wentOn = afterTheCall))
        takes(decide(device = at(10 * minute), wentOn = null))
    }

    @Test
    fun `row 10, a phone that went back lets the newer win`() {
        takes(afterThePhoneWentOn(phone = at(9 * minute), device = at(8 * minute)))
    }

    @Test
    fun `row 11, with no note the newer wins, and a clock that cannot be believed leaves the phone's place`() {
        val asked = { phoneAgo: Long?, deviceAgo: Long? ->
            decide(begun = Begun.LATER, sent = null, phoneAgo = phoneAgo, deviceAgo = deviceAgo)
        }

        keeps(asked(minute, 2 * minute))
        takes(asked(2 * minute, minute))
        keeps(asked(null, minute))
        keeps(asked(minute, null))
        startedOver(decide(begun = Begun.LATER, sent = null, device = at(minute), deviceAgo = 0))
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
