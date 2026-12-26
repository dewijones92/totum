package com.dewijones92.totum.playback.cast.control

import org.junit.Assert.assertEquals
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

    init {
        control.onEnded = { ended += it }
    }

    private fun original(
        startAtMs: Long = 0,
        kind: FileKind = hevc,
        theDeviceWouldNot: Boolean = true,
        otherWay: (Long) -> CastLoad? = { CastLoad("list", "application/x-mpegURL", "Film", it, picture = true) },
    ) = CastLoad("whole", kind.type, "Film", startAtMs, picture = true, file = FileFacts(kind, bytes = 9)) { atMs ->
        otherWays++
        otherWay(atMs)?.let { InsteadOfIt(it, theDeviceWouldNot) }
    }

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

        control.load(original(otherWay = { null }))
        goOn()

        assertEquals(listOf(true), ended)
    }

    @Test
    fun `a kind the device refused is remembered until it is let go, and another kind is still taken`() {
        device.refuses = { it.url == "whole" }
        control.load(original())
        goOn()

        assertEquals(TakesFile.No(NoOriginal.REFUSED_BEFORE), control.takes(hevc))
        assertEquals(TakesFile.As("video/mp4"), control.takes(FileKind("video/mp4", "avc1")))

        control.release()

        assertEquals(TakesFile.As("video/mp4"), control.takes(hevc))
    }

    @Test
    fun `a source that broke is no word against the device`() {
        device.refuses = { it.url == "whole" }

        control.load(original(theDeviceWouldNot = false))
        goOn()

        assertEquals("load list from 0", device.told.last())
        assertEquals(TakesFile.As("video/mp4"), control.takes(hevc))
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
        assertEquals(TakesFile.As("video/mp4"), control.takes(hevc))
    }
}
