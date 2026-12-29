package com.dewijones92.totum.playback.cast.control

import com.dewijones92.totum.domain.sending.Reason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OriginalFirstTest {

    private class Device : CastControl {
        val told = mutableListOf<String>()
        var refuses: (CastLoad) -> Boolean = { false }
        var during: () -> Unit = {}
        var at: CastReading? = null
        var canStartPaused = false
        override var startsPaused = false
            set(value) {
                field = value && canStartPaused
            }
        override var onEnded: (failed: Boolean) -> Unit = {}
        override var whyFailed: WhyItFailed? = null
        override var onLost: (reason: String) -> Unit = {}
        override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) =
            error("a whole load is wanted")

        override fun load(what: CastLoad) {
            told += "load ${what.url} from ${what.startAtMs}" + if (startsPaused) " paused" else ""
            during()
            if (refuses(what)) onEnded(true)
        }

        override fun pause(paused: Boolean) {
            told += "pause $paused"
        }

        override fun seek(positionMs: Long) {
            told += "seek $positionMs"
        }

        override fun volume(percent: Int) = Unit
        override fun volumePercent(): Int? = null
        override fun stop() {
            told += "stop"
        }

        override fun release() {
            told += "release"
        }

        override fun reading(): CastReading? = at
        override suspend fun reachable(): Boolean = true
    }

    private val device = Device()
    private val waiting = ArrayDeque<() -> Unit>()
    private val control = OriginalFirst("TV", device) { waiting += it }
    private val ended = mutableListOf<Boolean>()
    private val hevc = FileKind("video/mp4", "hvc1")
    private var otherWays = 0
    private val played = mutableListOf<String>()

    init {
        control.onEnded = { ended += it }
    }

    private fun original(
        startAtMs: Long = 0,
        kind: FileKind = hevc,
        sourceTrouble: (() -> WhyItFailed?)? = null,
        otherWay: (Long) -> NextWay = { NextWay.Go(list(it)) },
    ) = CastLoad(
        "whole",
        kind.type,
        "Film",
        startAtMs,
        picture = true,
        file = FileFacts(kind, bytes = 9),
        ifRefused = { atMs ->
            otherWays++
            otherWay(atMs)
        },
        ifItPlays = { played += "whole" },
        sourceTrouble = sourceTrouble,
    )

    private fun list(atMs: Long, thenRefused: ((Long) -> NextWay)? = null) =
        CastLoad("list", "application/x-mpegURL", "Film", atMs, picture = true, ifRefused = thenRefused)

    private fun goOn() {
        while (waiting.isNotEmpty()) waiting.removeFirst()()
    }

    private fun deviceIsAt(positionMs: Long, playing: Boolean = true) {
        device.at = CastReading(positionMs, durationMs = 60_000, playing = playing, atMs = 0)
        control.reading()
    }

    @Test
    fun `an original the device will not play is sent the other way once, from its place, and is not told as failed`() {
        device.refuses = { it.url == "whole" }

        control.load(original(startAtMs = 12_000))
        goOn()

        assertEquals(listOf("load whole from 12000", "load list from 12000"), device.told)
        assertEquals(emptyList<Boolean>(), ended)
    }

    @Test
    fun `when the other way is refused too, that is one failure`() {
        device.refuses = { true }

        control.load(original())
        goOn()

        assertEquals(listOf("load whole from 0", "load list from 0"), device.told)
        assertEquals(listOf(true), ended)
    }

    @Test
    fun `where there is no other way the failure is told`() {
        device.refuses = { true }

        control.load(original(otherWay = { NextWay.Over(WhyItFailed("no way is left")) }))
        goOn()

        assertEquals(listOf(true), ended)
        assertEquals("no way is left", control.whyFailed?.why)
    }

    @Test
    fun `every way it has is tried once, and the last word of the device is told with ours`() {
        device.refuses = { true }
        device.whyFailed = WhyItFailed("701 it said", reason = Reason.REFUSED)
        val none = NextWay.Over(WhyItFailed("no way is left", reason = Reason.EVERY_WAY_WAS_REFUSED))

        control.load(original(otherWay = { at -> NextWay.Go(list(at) { later -> NextWay.Go(list(later) { none }) }) }))
        goOn()

        assertEquals(listOf("load whole from 0", "load list from 0", "load list from 0"), device.told)
        assertEquals(listOf(true), ended)
        assertEquals(Reason.EVERY_WAY_WAS_REFUSED, control.whyFailed?.reason)
        assertEquals("no way is left. 701 it said", control.whyFailed?.why)
    }

    @Test
    fun `a device that is gone, or a network that is, moves nothing on`() {
        listOf(Reason.NO_ANSWER, Reason.LOST, Reason.NO_ADDRESS, Reason.VPN_IN_THE_WAY).forEach { reason ->
            device.whyFailed = WhyItFailed("it does not answer", reason = reason)
            device.refuses = { true }

            control.load(original())
            goOn()

            assertEquals("$reason", 0, otherWays)
            assertEquals("$reason", reason, control.whyFailed?.reason)
        }
        assertEquals(4, ended.size)
    }

    @Test
    fun `that it plays is told once, when it has moved on, and never for one that was refused`() {
        control.load(original(startAtMs = 30_000))
        deviceIsAt(30_000)
        assertEquals(emptyList<String>(), played)

        deviceIsAt(33_000)
        deviceIsAt(36_000)

        assertEquals(listOf("whole"), played)
    }

    @Test
    fun `a film that has played and then stops with an error is told as failed`() {
        control.load(original(startAtMs = 30_000))
        deviceIsAt(30_000)
        deviceIsAt(33_000)

        device.onEnded(true)
        goOn()

        assertEquals(listOf(true), ended)
        assertEquals(0, otherWays)
    }

    @Test
    fun `when it stops with an error on the way the source is asked, and its trouble is the reason`() {
        val ranOut = WhyItFailed("its address ran out", reason = Reason.ADDRESS_RAN_OUT)
        listOf(ranOut, null).forEach { trouble ->
            device.whyFailed = WhyItFailed("it stopped")
            control.load(original(sourceTrouble = { trouble }))
            deviceIsAt(0)
            deviceIsAt(3_000)

            device.onEnded(true)
            assertEquals("not before the source has answered", emptyList<Boolean>(), ended)
            goOn()

            assertEquals(listOf(true), ended)
            assertEquals(trouble?.reason ?: Reason.STOPPED_WITH_AN_ERROR, control.whyFailed?.reason)
            assertEquals("no other way", 0, otherWays)
            ended.clear()
        }
    }

    @Test
    fun `what the source said comes too late for an item that is not on any more`() {
        control.load(original(sourceTrouble = { WhyItFailed("gone", reason = Reason.FILE_IS_GONE) }))
        deviceIsAt(0)
        deviceIsAt(3_000)
        device.onEnded(true)

        control.load(list(0))
        goOn()

        assertEquals(emptyList<Boolean>(), ended)
        assertNotEquals(Reason.FILE_IS_GONE, control.whyFailed?.reason)
    }

    @Test
    fun `the same error told twice does not end what is still on its way`() {
        control.load(original())

        device.onEnded(true)
        device.onEnded(true)
        goOn()

        assertEquals(listOf("load whole from 0", "load list from 0"), device.told)
        assertEquals(emptyList<Boolean>(), ended)
    }

    @Test
    fun `a device that says it plays and never leaves its place has not played it`() {
        control.load(original(startAtMs = 30_000))
        deviceIsAt(0)
        deviceIsAt(30_000)
        deviceIsAt(30_000)

        device.onEnded(true)
        goOn()

        assertEquals("load list from 30000", device.told.last())
    }

    @Test
    fun `an end is an end`() {
        control.load(original())

        device.onEnded(false)
        goOn()

        assertEquals(listOf(false), ended)
        assertEquals(0, otherWays)
    }

    @Test
    fun `a pause and a jump made while it changes over are kept`() {
        device.refuses = { it.url == "whole" }
        control.load(original())
        control.pause(true)
        control.seek(40_000)

        goOn()

        assertEquals(listOf("load list from 40000", "pause true"), device.told.takeLast(2))
    }

    @Test
    fun `an original sent paused goes the other way paused, with nothing after it`() {
        device.canStartPaused = true
        device.refuses = { it.url == "whole" }
        control.startsPaused = true

        control.load(original())
        goOn()

        assertEquals(listOf("load whole from 0 paused", "load list from 0 paused"), device.told)
    }

    @Test
    fun `the other way starts as was last asked, and the next item does not take that over`() {
        device.canStartPaused = true
        device.refuses = { it.url == "whole" }
        control.load(original())
        control.pause(true)

        goOn()
        control.load(CastLoad("next", "audio/mpeg", "Song", 0, picture = false))

        val told = listOf("load whole from 0", "pause true", "load list from 0 paused", "load next from 0")
        assertEquals(told, device.told)
    }

    @Test
    fun `play pressed while the other way is being loaded paused is not lost`() {
        device.canStartPaused = true
        device.refuses = { it.url == "whole" }
        control.startsPaused = true
        control.load(original())
        device.during = { control.pause(false) }

        goOn()

        assertEquals(listOf("load list from 0 paused", "pause false", "pause false"), device.told.takeLast(3))
    }

    @Test
    fun `a jump made while the other way is being loaded is made again`() {
        device.refuses = { it.url == "whole" }
        control.load(original())
        device.during = { control.seek(40_000) }

        goOn()

        assertEquals(listOf("load list from 0", "seek 40000", "seek 40000"), device.told.takeLast(3))
    }

    @Test
    fun `a stop while it changes over loads nothing more`() {
        device.refuses = { it.url == "whole" }
        control.load(original())

        control.stop()
        goOn()

        assertEquals(listOf("load whole from 0", "stop"), device.told)
        assertEquals(emptyList<Boolean>(), ended)
    }

    @Test
    fun `a stop that comes while the other way is being loaded still stops the device`() {
        device.refuses = { it.url == "whole" }
        control.load(original())
        device.during = { control.stop() }

        goOn()

        assertEquals("stop", device.told.last())
        assertTrue(device.told.lastIndexOf("stop") > device.told.lastIndexOf("load list from 0"))
        assertEquals(2, device.told.count { it == "stop" })
    }

    @Test
    fun `the next item is not replaced by the other way of the last one`() {
        device.refuses = { it.url == "whole" }
        control.load(original())
        control.load(CastLoad("next", "audio/mpeg", "Song", 0, picture = false))

        goOn()

        assertEquals("load next from 0", device.told.last())
    }
}
