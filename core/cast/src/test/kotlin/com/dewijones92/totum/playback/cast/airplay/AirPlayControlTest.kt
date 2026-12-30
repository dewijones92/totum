package com.dewijones92.totum.playback.cast.airplay

import com.dewijones92.totum.playback.cast.CastFormat
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.runSuspend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class AirPlayControlTest {

    private fun waitUntil(timeoutMs: Long = 2_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Thread.sleep(15)
        }
    }

    @Test
    fun `Video v2 full lifecycle pair, load, playbackInfo CMTime, pause, resume, seek, itemPlayedToEnd, stop`() {
        FakeAirPlayServer(pin = "1234", v2Only = true).use { server ->
            val creds = AirPlayPairingSession("127.0.0.1", server.port).use { p ->
                p.begin()
                p.finish("1234")
            }
            val ended = CopyOnWriteArrayList<Boolean>()
            var now = 100_000L
            val control = AirPlayControl(
                host = "127.0.0.1",
                label = "Fake LG",
                port = server.port,
                features = server.features,
                deviceId = server.deviceId,
                credentialsProvider = { creds },
                clock = { now },
                polls = false,
            ).also { it.onEnded = { failed -> ended += failed } }

            assertEquals(CastFormat.HLS, control.format)
            assertEquals("it is told one address and no more", Takes.NO, control.readsSubtitlesBeside)
            assertTrue(control.keepsAddressesPrivate)
            assertTrue(control.showsPictures)
            assertTrue(control.volumeRefusal().isNotEmpty())
            assertNull(control.volumePercent())
            control.volume(50) // refused, never throws

            assertTrue(runSuspend { control.reachable() })
            assertEquals("OLED65C24LA", control.model)

            control.load("http://192.168.0.5:8771/c/ab/hls.m3u8", CastFormat.HLS.mime, "Test Video", 12_500L, false)

            // Verify SETUP base -> RECORD -> /feedback -> SETUP 130 -> insertPlayQueueItem -> setProperty -> setRate
            assertEquals(
                listOf("insertPlayQueueItem", "setProperty", "setRate"),
                server.v2Commands.take(3).map { it["type"] },
            )
            val queuedItem = server.v2Commands[0]["item"] as Map<*, *>
            assertEquals("http://192.168.0.5:8771/c/ab/hls.m3u8", queuedItem["Content-Location"])
            assertEquals("streaming", queuedItem["mediaType"])
            val startPos = queuedItem["Start-Position"] as Map<*, *>
            assertEquals(12_500_000_000L, startPos["value"])
            assertEquals(1_000_000_000L, startPos["timescale"])

            // Poll playbackInfo over encrypted control + encrypted event channel
            server.positionMs = 4_083L
            server.durationMs = 600_000L
            control.pollOnce()
            waitUntil { control.reading()?.positionMs == 4_083L }
            val r1 = control.reading()!!
            assertEquals(4_083L, r1.positionMs)
            assertEquals(600_000L, r1.durationMs)
            assertTrue(r1.playing)

            // Pause & resume via setRate
            control.pause(true)
            waitUntil { server.rate == 0.0 && control.reading()?.playing == false }
            assertFalse(control.reading()!!.playing)

            control.pause(false)
            waitUntil { server.rate == 1.0 && control.reading()?.playing == true }
            assertTrue(control.reading()!!.playing)

            // Seek with kind="request" and item={uuid}
            control.seek(61_000L)
            waitUntil { server.positionMs == 61_000L }
            val seekCmd = server.v2Commands.last { it["type"] == "seek" }
            assertEquals("request", seekCmd["kind"])
            assertEquals(server.itemUuid, (seekCmd["item"] as Map<*, *>)["uuid"])
            assertEquals(61_000L, (seekCmd["time"] as Map<*, *>)["value"])
            assertEquals(1_000L, (seekCmd["time"] as Map<*, *>)["timescale"])

            // Push itemPlayedToEnd over encrypted event channel -> onEnded(false) once
            server.pushEvent(mapOf("type" to "notification", "name" to "itemPlayedToEnd"))
            waitUntil { ended.isNotEmpty() }
            assertEquals(listOf(false), ended)

            // Stop cleans up cleanly and sends TEARDOWN when active
            control.load("http://192.168.0.5:8771/c/cd/hls.m3u8", CastFormat.HLS.mime, "Second", 0L, picture = false)
            control.stop()
            assertTrue(server.requests.any { it.startsWith("TEARDOWN ") })
            assertNull(control.reading())
            assertEquals(1, ended.size) // stop did not fire onEnded
        }
    }

    @Test
    fun `Video v2 itemFailedToPlayToEnd triggers onEnded(true)`() {
        FakeAirPlayServer(pin = "2468", v2Only = true).use { server ->
            val creds = AirPlayPairingSession("127.0.0.1", server.port).use { p ->
                p.begin()
                p.finish("2468")
            }
            val ended = CopyOnWriteArrayList<Boolean>()
            val control = AirPlayControl(
                host = "127.0.0.1",
                label = "Fake LG",
                port = server.port,
                features = server.features,
                deviceId = server.deviceId,
                credentialsProvider = { creds },
                polls = false,
            ).also { it.onEnded = { failed -> ended += failed } }

            control.load("http://192.168.0.5:8771/c/ab/hls.m3u8", CastFormat.HLS.mime, "Broken", 0L, picture = false)
            server.pushEvent(
                mapOf("type" to "notification", "name" to "itemFailedToPlayToEnd", "params" to "decode error")
            )
            waitUntil { ended.isNotEmpty() }
            assertEquals(listOf(true), ended)
            control.release()
        }
    }

    @Test
    fun `Video v1 full lifecycle play, playback-info XML polling, pause, resume, scrub, end, stop`() {
        FakeAirPlayServer(v2Only = false).use { server ->
            val ended = CopyOnWriteArrayList<Boolean>()
            val control = AirPlayControl(
                host = "127.0.0.1",
                label = "AppleTV3",
                port = server.port,
                features = server.features,
                polls = false,
            ).also { it.onEnded = { failed -> ended += failed } }

            assertTrue(runSuspend { control.reachable() })
            assertEquals("AppleTV3,2", control.model)

            control.load("http://192.168.0.5:8771/c/v1/hls.m3u8", CastFormat.HLS.mime, "V1 Show", 12_500L, false)
            assertTrue(server.v1Calls.any { it.startsWith("play:http://192.168.0.5:8771/c/v1/hls.m3u8@12.5") })

            server.positionMs = 15_000L
            server.durationMs = 120_000L
            control.pollOnce()
            val reading = control.reading()
            assertNotNull(reading)
            assertEquals(15_000L, reading!!.positionMs)
            assertEquals(120_000L, reading.durationMs)
            assertTrue(reading.playing)

            control.pause(true)
            assertEquals(0.0, server.rate, 1e-6)
            control.pause(false)
            assertEquals(1.0, server.rate, 1e-6)

            control.seek(30_000L)
            assertEquals(30_000L, server.positionMs)
            assertEquals("until the next look the place is our guess", true, control.reading()?.isOwnGuess)
            control.pollOnce()
            assertEquals("then it is the TV's word", false, control.reading()?.isOwnGuess)

            // Natural end when playback-info reports readyToPlay=false after playing
            server.v1Ended = true
            control.pollOnce()
            assertEquals(listOf(false), ended)

            // Reload and stop sends POST /stop without firing onEnded
            control.load("http://192.168.0.5:8771/c/v1/next.m3u8", CastFormat.HLS.mime, "Next", 0L, picture = false)
            control.stop()
            assertTrue(server.v1Calls.contains("/stop"))
            assertEquals(1, ended.size)

            assertEquals("each load is an item of its own", 2, server.v1Items.distinct().size)
            assertEquals("and a session of its own", 2, server.v1Sessions.distinct().size)
            val asked = server.requests.count { it.substringAfter(' ').substringBefore('?') in V1_ADDRESSES }
            assertEquals("every request says which session it belongs to", asked, server.v1Sessions.size)
        }
    }

    private class V1Play(server: FakeAirPlayServer) {
        var now = 0L
        val told = mutableListOf<String>()
        val control = AirPlayControl(
            host = "127.0.0.1",
            label = "AppleTV3",
            port = server.port,
            features = server.features,
            clock = { now },
            polls = false,
        ).also {
            it.onEnded = { failed -> told += "ended, failed=$failed" }
            it.onLost = { told += "lost" }
            it.load("http://192.168.0.5:8771/c/v1/hls.m3u8", CastFormat.HLS.mime, "V1 Show", 0L, picture = false)
        }
    }

    private fun toldWhenItHangsUp(atMs: Long): List<String> = FakeAirPlayServer(v2Only = false).use { server ->
        val play = V1Play(server)
        server.positionMs = atMs
        server.durationMs = 60_000L
        play.control.pollOnce()

        play.now += 1_000L
        server.hangsUpWhenAsked = true
        play.control.pollOnce()
        play.told
    }

    @Test
    fun `a v1 receiver that hangs up at the end of the item has finished it`() {
        assertEquals(listOf("ended, failed=false"), toldWhenItHangsUp(atMs = 58_500L))
    }

    @Test
    fun `a v1 receiver that hangs up in the middle of the item is lost`() {
        assertEquals(listOf("lost"), toldWhenItHangsUp(atMs = 30_000L))
    }

    @Test
    fun `a live stream on a v1 receiver has a place and no length, and a wait in it is not its end`() {
        FakeAirPlayServer(v2Only = false).use { server ->
            val play = V1Play(server)
            server.durationMs = 0L
            server.positionMs = 7_000L
            play.control.pollOnce()

            val reading = play.control.reading()
            assertEquals(7_000L, reading?.positionMs)
            assertEquals(null, reading?.durationMs)
            assertEquals(true, reading?.playing)

            server.v1Ended = true
            play.control.pollOnce()
            assertEquals(emptyList<String>(), play.told)
        }
    }

    private companion object {
        val V1_ADDRESSES = setOf("/play", "/playback-info", "/rate", "/scrub", "/stop")
    }
}
