package com.dewijones92.totum.playback.cast

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SendingText
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.failure
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.FileFacts
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.OriginalFirst
import com.dewijones92.totum.playback.cast.control.ScreenControl
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import com.dewijones92.totum.playback.cast.tv.TotumTvControl
import com.dewijones92.totum.playback.cast.tv.TvFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.lang.reflect.Proxy

class WhatPlaysThereIsToldTest {

    private var told: List<Sending> = emptyList()
    private val recorder = SendingRecorder(Receiver("TV")) { told = it }

    private fun state(kind: StepKind) = told.single().steps.first { it.kind == kind }.state

    private fun player(plays: Boolean, item: MediaItem): Player =
        Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            when (method.name) {
                "isPlaying" -> plays
                "getCurrentMediaItem" -> item
                else -> error("not asked for: ${method.name}")
            }
        } as Player

    private fun item(id: String) = MediaItem.Builder().setMediaId(id).build()

    @Test
    fun `an item is told as playing when the device plays it, not before`() {
        recorder.begin("film")
        val watch = SendingWatch({ recorder })

        watch.look(player(plays = false, item("film")))
        assertEquals(StepState.Waiting, state(StepKind.PLAYING))

        watch.look(player(plays = true, item("film")))
        assertTrue(state(StepKind.PLAYING) is StepState.Done)
    }

    @Test
    fun `a receiver that names nothing plays what Totum sent it`() {
        recorder.begin("film")
        val watch = SendingWatch({ recorder }, sentItem = { item("film") })

        watch.look(player(plays = true, item("")))

        assertTrue(state(StepKind.PLAYING) is StepState.Done)
    }

    private val link = ScreenLink(key = null, page = { ByteArray(0) })
    private val listeners = ScreenListeners(link, "tv", ScreenWords(closed = "closed", silent = "silent"))
    private val aTotumTv =
        ScreenControl("tv", link, listeners, "tv", wordsFor = { TotumTvControl.wordsFor(TvFailure.read(it)) })
            .listening()

    private fun loads(
        control: CastControl,
        stream: NearbyStream = NearbyStream("http://192.0.2.5/c/film/hls.m3u8", direct = false, picture = true),
        plays: Boolean = true,
    ): CastControlBridge<FakeItem> {
        val player = bridge(
            urlFor = { item, _ ->
                recorder.begin(item.id)
                stream
            },
            sendings = { recorder },
        )
        player.attach(control)
        player.setMediaItems(listOf(FakeItem("film", "film")), startIndex = 0, startPositionMs = 0)
        player.setPlayWhenReady(plays)
        player.prepare()
        return player
    }

    @Test
    fun `a device that took the item was asked to play it, and now has to begin`() {
        loads(FakeCastControl())

        assertTrue(state(StepKind.ASKED_TO_PLAY) is StepState.Done)
        assertTrue(state(StepKind.PLAYING) is StepState.Going)
    }

    @Test
    fun `a device that refuses it is told with its own words`() {
        loads(FakeCastControl().apply { onLoad = { throw IOException("701 transition not available") } })

        val failed = state(StepKind.ASKED_TO_PLAY) as StepState.Failed
        assertEquals(Reason.REFUSED, failed.why.reason)
        assertEquals("701 transition not available", failed.why.said?.words)
    }

    @Test
    fun `a device that refuses it while it is handed over has failed, and is not waited for`() {
        val control = FakeCastControl()
        control.onLoad = {
            assertTrue(state(StepKind.ASKED_TO_PLAY) is StepState.Going)
            control.onEnded(true)
        }

        loads(control)

        assertEquals(Reason.STOPPED_WITH_AN_ERROR, (state(StepKind.PLAYING) as StepState.Failed).why.reason)
        assertTrue("it was asked for", state(StepKind.ASKED_TO_PLAY) is StepState.Done)
        assertFalse(told.single().steps.any { it.state is StepState.Going })
    }

    @Test
    fun `a refused original with no other way ends as a failure, and is not waited for`() {
        val device = FakeCastControl().apply { onLoad = { onEnded(true) } }
        val url = "http://192.0.2.5/c/film/original.mp4"
        val file = FileFacts(FileKind("video/mp4", "hvc1"), bytes = 9)
        val original = NearbyStream(url, direct = false, picture = true) { title, startAtMs ->
            val noWayIsLeft = { _: Long ->
                assertNull("it has not failed yet", told.single().failure)
                recorder.tryAnotherWay("film", Why(Reason.REFUSED))
                NextWay.Over(WhyItFailed("no way is left", reason = Reason.EVERY_WAY_WAS_REFUSED))
            }
            CastLoad(url, "video/mp4", title, startAtMs, picture = true, file = file, noWayIsLeft)
        }

        loads(OriginalFirst("TV", device) { goOn -> goOn() }, original)

        assertEquals(1, device.whole.size)
        assertEquals(Reason.REFUSED, told.single().tried.single().why.reason)
        assertEquals(Reason.EVERY_WAY_WAS_REFUSED, told.single().failure?.reason)
        assertFalse(told.single().steps.any { it.state is StepState.Going })
    }

    @Test
    fun `a Totum TV whose refusal is there before its load is noted keeps its reason, and no step goes on`() {
        val why = TvFailure(TvFailure.Kind.PICTURE, "HEVC 2160p").onTheWire()
        val refused = ScreenReport(0, playing = false, buffering = false, ended = false, why, atMs = 10_000, load = 1)
        val answersAtOnce = object : CastControl by aTotumTv {
            override fun load(what: CastLoad) {
                aTotumTv.load(what)
                listeners.report("tv", refused)
            }
        }

        loads(answersAtOnce)

        val failed = state(StepKind.PLAYING) as StepState.Failed
        assertEquals(Reason.CANNOT_PLAY_THIS_FORMAT, failed.why.reason)
        assertTrue(state(StepKind.ASKED_TO_PLAY) is StepState.Done)
        assertFalse(told.single().steps.any { it.state is StepState.Going })
    }

    @Test
    fun `a film that a Totum TV still loads is not told as playing until it plays`() {
        val phone = loads(aTotumTv)
        val watch = SendingWatch({ recorder })
        fun theTvSays(buffering: Boolean) {
            val said = ScreenReport(0, playing = true, buffering, ended = false, error = null, atMs = 10_000, load = 1)
            listeners.report("tv", said)
            phone.pollOnce()
            val now = phone.snapshot()
            val plays = now.playWhenReady && now.playbackState == Player.STATE_READY
            watch.look(player(plays, item("film")))
        }

        theTvSays(buffering = true)
        assertTrue(state(StepKind.PLAYING) is StepState.Going)

        theTvSays(buffering = false)
        assertTrue(state(StepKind.PLAYING) is StepState.Done)
    }

    @Test
    fun `an item with no address for this device fails on the card, with what can be done`() {
        val tv = FakeCastControl()
        val player = bridge(urlFor = { _, _ -> null }, sendings = { recorder })
        player.attach(tv)

        player.playsFromTheApp("live")

        assertEquals(emptyList<String>(), tv.loads)
        assertEquals("live", told.single().itemId)
        assertEquals(Reason.THIS_WAY_CANNOT_CARRY_IT, told.single().failure?.reason)
    }

    @Test
    fun `where the queue goes on past a refusal, the message has it and the card is about the next item`() {
        val forTheMessage = mutableListOf<NearbyRefusal>()
        val tv = FakeCastControl()
        val player = bridge(
            urlFor = { item, _ ->
                recorder.begin(item.id)
                NearbyStream("http://192.0.2.5/c/${item.id}/hls.m3u8", direct = false, picture = true)
            },
            onRefused = { forTheMessage += it },
            sendings = { recorder },
        )
        player.attach(tv)
        player.playsFromTheApp("song")
        listOf(1_000L, 30_000L).forEach { tv.hears(player, it) }
        tv.onLoad = { throw IOException("cannot play this") }
        player.setMediaItems(listOf(FakeItem("film", "film")), startIndex = 0, startPositionMs = 0)
        tv.onLoad = {}
        player.playsFromTheApp("next")

        assertEquals(listOf(NearbyRefusal("film", "cannot play this", 0L, mayMoveOn = true)), forTheMessage)
        val card = SendingsHeard().apply { take(told.map(SendingText::write)) }.about("next")
        assertEquals("next", card?.itemId)
        assertNull(card?.failure)
    }

    @Test
    fun `a device that stops with an error did not finish it`() {
        val control = FakeCastControl()
        loads(control)

        control.onEnded(true)

        assertEquals(Reason.STOPPED_WITH_AN_ERROR, (state(StepKind.PLAYING) as StepState.Failed).why.reason)
    }

    @Test
    fun `a device that says why it cannot play it has its reason and its advice on the card`() {
        val why = WhyItFailed("it has no decoder for HEVC", "Play it on this phone.", Reason.CANNOT_PLAY_THIS_FORMAT)
        val control = FakeCastControl(whyFailed = why)
        loads(control)

        control.onEnded(true)

        val failed = (state(StepKind.PLAYING) as StepState.Failed).why
        assertEquals(Reason.CANNOT_PLAY_THIS_FORMAT, failed.reason)
        assertEquals("it has no decoder for HEVC. Play it on this phone", failed.said?.words)
    }

    @Test
    fun `an item that is sent paused is not told as about to begin`() {
        val control = FakeCastControl(canStartPaused = true)
        loads(control, plays = false)

        assertTrue(state(StepKind.ASKED_TO_PLAY) is StepState.Done)
        assertEquals(StepState.Waiting, state(StepKind.PLAYING))
        assertEquals(emptyList<String>(), control.calls.filter { it.startsWith("pause") })
    }

    @Test
    fun `the app hears about its item, or about the device alone, and never about another item`() {
        val heard = SendingsHeard()
        heard.take(listOf(SendingText.write(Sending(to = Receiver("TV"))), "no sending at all"))
        assertEquals("TV", heard.about("film")?.to?.name)

        heard.take(listOf(SendingText.write(Sending("song", Receiver("TV")))))
        assertNull(heard.about("film"))
        assertEquals("song", heard.about("song")?.itemId)

        heard.take(emptyList())
        assertNull(heard.about("song"))
    }
}
