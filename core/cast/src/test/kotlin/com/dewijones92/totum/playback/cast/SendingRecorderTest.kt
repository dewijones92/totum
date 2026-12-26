package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Fetched
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendNow
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Tried
import com.dewijones92.totum.domain.sending.Unseen
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.isPlaying
import com.dewijones92.totum.domain.sending.now
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SendingRecorderTest {

    private var clock = 1_000L
    private val told = mutableListOf<List<Sending>>()
    private val times = UsualTimes()
    private val recorder = SendingRecorder(Receiver("TV", SendWay.DLNA), times, { clock }) { told += it }

    private val last: Sending get() = told.last().last()

    private fun state(kind: StepKind, of: Sending = last) = of.steps.first { it.kind == kind }.state

    private fun connect() {
        recorder.going(StepKind.CONNECTED)
        clock += 400
        recorder.done(StepKind.CONNECTED)
    }

    @Test
    fun `a device that is only being connected to is told without an item`() {
        recorder.going(StepKind.CONNECTED)

        assertNull(last.itemId)
        assertEquals(SendNow.Doing(StepKind.CONNECTED), last.now())

        clock += 400
        recorder.done(StepKind.CONNECTED)
        assertEquals(StepState.Done(400), state(StepKind.CONNECTED))
    }

    @Test
    fun `an item has the steps of its device before its own, with the time each took`() {
        connect()
        recorder.begin("film")
        recorder.going(StepKind.ASKED_TO_PLAY, "film")
        clock += 600
        recorder.done(StepKind.ASKED_TO_PLAY, "film")

        assertEquals(StepKind.OF_THE_DEVICE + StepKind.OF_AN_ITEM, last.steps.map { it.kind })
        assertEquals(StepState.Done(400), state(StepKind.CONNECTED))
        assertEquals(StepState.Done(600), state(StepKind.ASKED_TO_PLAY))
        assertEquals("film", last.itemId)
    }

    @Test
    fun `a step that is not needed does not begin`() {
        recorder.begin("song")
        recorder.notNeeded(StepKind.FETCHES_PICTURE, "song")
        recorder.going(StepKind.FETCHES_PICTURE, "song")

        assertEquals(StepState.NotNeeded, state(StepKind.FETCHES_PICTURE))
    }

    @Test
    fun `once it plays nothing hangs any more, and what was not seen is not ticked`() {
        connect()
        recorder.begin("film")
        recorder.notNeeded(StepKind.MADE_READY, "film")
        recorder.going(StepKind.ASKED_TO_PLAY, "film")
        recorder.hangs(StepKind.FETCHES_SOUND, "film")
        assertTrue(last.now() is SendNow.Hangs)

        clock += 3_000
        recorder.done(StepKind.PLAYING, "film")

        assertTrue(last.isPlaying)
        assertEquals(3_000L, last.playedAfterMs)
        assertEquals(StepState.NotNeeded, state(StepKind.MADE_READY))
        assertEquals(StepState.Done(3_000), state(StepKind.ASKED_TO_PLAY))
        assertEquals(StepState.Done(3_000), state(StepKind.FETCHES_SOUND))
        assertEquals(StepState.CannotSee(Unseen.THE_DEVICE_DOES_NOT_SAY), state(StepKind.FETCHES_PICTURE))
    }

    @Test
    fun `a step that failed and went well after all is no failure once it plays`() {
        recorder.begin("film")
        recorder.failed(StepKind.ASKED_TO_PLAY, Why(Reason.NO_ANSWER), "film")
        assertTrue(last.now() is SendNow.Failed)

        recorder.done(StepKind.PLAYING, "film")

        assertTrue(last.now() is SendNow.OnTheDevice)
    }

    @Test
    fun `playing that is said again and again is told once`() {
        recorder.begin("film")
        recorder.done(StepKind.PLAYING, "film")
        val before = told.size

        repeat(100) { recorder.done(StepKind.PLAYING, "film") }

        assertEquals(before, told.size)
    }

    @Test
    fun `a way that is dropped is kept with its reason, and the next one starts afresh`() {
        recorder.begin("film")
        val asItIs = Part.Sent(Shape("hvc1", height = 2160), Made.AsItIs)
        recorder.about("film") { copy(picture = asItIs) }
        recorder.going(StepKind.ASKED_TO_PLAY, "film")
        clock += 3_000
        val why = Why(Reason.REFUSED, "701")

        recorder.tryAnotherWay("film", why)

        assertEquals(listOf(Tried(asItIs, Part.Unknown, why, 3_000)), last.tried)
        assertEquals(StepState.Waiting, state(StepKind.ASKED_TO_PLAY))
        assertEquals(Part.Unknown, last.picture)

        recorder.tryAnotherWay("film", Why(Reason.TOO_SLOW))
        assertEquals(listOf(Reason.REFUSED, Reason.TOO_SLOW), last.tried.map { it.why.reason })
    }

    @Test
    fun `what comes late about an item that was let go is passed over`() {
        recorder.begin("film")
        recorder.begin("next")
        recorder.forget("film")
        val before = told.size

        recorder.done(StepKind.PLAYING, "film")
        recorder.about("film") { copy(fetched = Fetched(1)) }
        recorder.tryAnotherWay("film", Why())

        assertEquals(before, told.size)
        assertEquals(listOf("next"), told.last().map { it.itemId })
    }

    @Test
    fun `a device that is lost is a failure for every item on it`() {
        connect()
        recorder.begin("film")
        recorder.done(StepKind.PLAYING, "film")
        recorder.begin("next")

        recorder.failed(StepKind.CONNECTED, Why(Reason.LOST))

        assertEquals(2, told.last().size)
        told.last().forEach { assertEquals(SendNow.Failed(StepKind.CONNECTED, Why(Reason.LOST)), it.now()) }
    }

    @Test
    fun `how long a step usually takes is known after three, and by its way of sending`() {
        listOf(1_000L, 9_000L, 2_000L).forEach { times.took(SendWay.DLNA, StepKind.FETCHES_SOUND, it) }
        times.took(SendWay.AIRPLAY, StepKind.FETCHES_SOUND, 50)
        recorder.begin("film")

        recorder.hangs(StepKind.FETCHES_SOUND, "film")

        assertEquals(StepState.Hangs(clock, usuallyMs = 2_000), state(StepKind.FETCHES_SOUND))
        assertNull(times.of(SendWay.AIRPLAY, StepKind.FETCHES_SOUND))
    }

    @Test
    fun `what the device says of itself later is on every item, and a step that is done stays done`() {
        connect()
        recorder.begin("film")
        recorder.receiver { it.copy(model = "Kodi 21") }
        recorder.done(StepKind.ASKED_TO_PLAY, "film")
        recorder.going(StepKind.ASKED_TO_PLAY, "film")
        recorder.hangs(StepKind.ASKED_TO_PLAY, "film")

        assertEquals("Kodi 21", last.to.model)
        assertEquals(StepState.Done(null), state(StepKind.ASKED_TO_PLAY))
    }

    @Test
    fun `a failure that is over puts its step back to what it was, and one with another reason stays`() {
        val boom = Why(Reason.CANNOT_BE_READ, "boom")
        recorder.begin("film")
        recorder.done(StepKind.MADE_READY, "film")
        recorder.cannotSee(StepKind.FETCHES_SOUND, Unseen.FETCHED_ELSEWHERE, "film")
        recorder.failed(StepKind.MADE_READY, Why(Reason.SOURCE_NOT_REACHED), "film")
        recorder.failed(StepKind.FETCHES_SOUND, boom, "film")
        recorder.failed(StepKind.FETCHES_SOUND, boom, "film")

        recorder.takeBack(boom, "film")

        assertEquals(StepState.CannotSee(Unseen.FETCHED_ELSEWHERE), state(StepKind.FETCHES_SOUND))
        assertTrue(state(StepKind.MADE_READY) is StepState.Failed)
        recorder.takeBack(Why(Reason.SOURCE_NOT_REACHED), "film")
        assertTrue(state(StepKind.MADE_READY) is StepState.Done)
    }
}
