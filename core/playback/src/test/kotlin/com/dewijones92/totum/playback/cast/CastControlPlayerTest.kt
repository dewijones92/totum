package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.playback.cast.airplay.AirPlayControl
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.FileFacts
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executor

class CastControlPlayerTest {

    @Test
    fun `load transitions IDLE to BUFFERING to READY and extrapolates position smoothly`() {
        var clockMs = 1_000L
        val control = FakeCastControl()
        val player = bridge(now = { clockMs })
        player.attach(control)
        assertEquals(Player.STATE_IDLE, player.snapshot().playbackState)

        player.setPlayWhenReady(true)
        player.setMediaItems(listOf(FakeItem("ep1", "Episode 1")), startIndex = 0, startPositionMs = 15_000L)
        player.prepare()

        assertEquals(Player.STATE_BUFFERING, player.snapshot().playbackState)
        assertEquals(15_000L, player.positionNow())
        assertEquals(
            listOf("load:http://192.168.0.5:8765/c/ep1/hls.m3u8|application/vnd.apple.mpegurl|Episode 1|15000"),
            control.calls,
        )

        control.currentReading = CastReading(positionMs = 16_000L, durationMs = 300_000L, playing = true, atMs = 1_000L)
        player.pollOnce()

        assertEquals(Player.STATE_READY, player.snapshot().playbackState)
        assertEquals(300_000L, player.snapshot().durationMs)
        clockMs = 3_500L
        assertEquals(18_500L, player.positionNow())
    }

    @Test
    fun `the speed reaches the device, and every item sent after it is told the speed first`() {
        val control = FakeCastControl()
        val player = bridge()
        player.setRate(1.5f)
        player.attach(control)
        player.setMediaItems(listOf(FakeItem("ep1", "Episode 1")), startIndex = 0, startPositionMs = 0L)
        player.prepare()

        player.setRate(2f)

        assertEquals(listOf(1.5f, 2f), control.rates)
    }

    @Test
    fun `a device that says why it failed is quoted`() {
        val refusals = mutableListOf<NearbyRefusal>()
        val control = FakeCastControl(whyFailed = WhyItFailed("it has no decoder for this", "Play it on this phone."))
        val player = bridge(onRefused = { refusals += it })
        player.attach(control)
        player.playsFromTheApp("film")

        control.onEnded(true)

        assertEquals(listOf("it has no decoder for this"), refusals.map { it.reason })
    }

    @Test
    fun `the device is told of every item whether it is sent with a picture`() {
        val control = FakeCastControl()
        val player = bridge(urlFor = { item, _ ->
            NearbyStream("http://192.168.0.5:8765/c/${item.id}/hls.m3u8", direct = false, picture = item.id == "film")
        })
        player.attach(control)

        listOf("film", "song").forEach { id ->
            player.stop()
            player.setMediaItems(listOf(FakeItem(id, id)), startIndex = 0, startPositionMs = 0L)
            player.prepare()
        }

        assertEquals(listOf(true, false), control.pictures)
    }

    @Test
    fun `an original is loaded with what it is and with its other way`() {
        val kind = FileKind("video/mp4", "hvc1")
        val control = FakeCastControl()
        val player = bridge(urlFor = { item, _ ->
            val url = "http://192.168.0.5:8765/c/${item.id}/original.mp4"
            NearbyStream(url, direct = false, picture = true) { title, startAtMs ->
                val over = NextWay.Over(WhyItFailed("no way is left"))
                CastLoad(url, kind.type, title, startAtMs, picture = true, file = FileFacts(kind, 9), { over })
            }
        })
        player.attach(control)

        player.setMediaItems(listOf(FakeItem("film", "Film")), startIndex = 0, startPositionMs = 15_000L)
        player.prepare()

        val load = control.whole.single()
        assertEquals(listOf("load:${load.url}|video/mp4|Film|15000"), control.calls.filter { it.startsWith("load") })
        assertEquals(kind, load.file?.kind)
        assertNotNull(load.ifRefused)
    }

    @Test
    fun `a pause and a resume on the device itself reach the phone, and buffering does not`() {
        var clockMs = 1_000L
        val control = FakeCastControl()
        val player = bridge(now = { clockMs })
        player.attach(control)
        player.setPlayWhenReady(true)
        player.setMediaItems(listOf(FakeItem("ep1", "Episode 1")), startIndex = 0, startPositionMs = 0L)
        player.prepare()

        fun heard(playing: Boolean, paused: Boolean): Boolean {
            clockMs += 10_000
            control.currentReading = CastReading(clockMs, 300_000L, playing, clockMs, paused)
            player.pollOnce()
            return player.snapshot().playWhenReady
        }

        assertTrue(heard(playing = true, paused = false))
        assertTrue("buffering is not a pause", heard(playing = false, paused = false))
        assertFalse("paused on the device", heard(playing = false, paused = true))
        assertTrue("resumed on the device", heard(playing = true, paused = false))
        assertFalse("nothing was sent back to it", control.calls.any { it.startsWith("pause") })
    }

    @Test
    fun `setPlayWhenReady before prepare pauses right after load without sending premature pause`() {
        val control = FakeCastControl()
        val player = bridge()
        player.attach(control)

        player.setPlayWhenReady(false)
        assertTrue("no pause before prepare", control.calls.isEmpty())

        player.setMediaItems(listOf(FakeItem("ep1", "Paused Start")), startIndex = 0, startPositionMs = 0L)
        player.prepare()

        assertEquals(
            listOf(
                "load:http://192.168.0.5:8765/c/ep1/hls.m3u8|application/vnd.apple.mpegurl|Paused Start|0",
                "pause:true",
            ),
            control.calls,
        )
        player.setPlayWhenReady(true)
        assertEquals("pause:false", control.calls.last())
    }

    @Test
    fun `a pause that fails right after the load leaves a line in the trail`() {
        Breadcrumbs.clear()
        val player = bridge()
        player.attach(FakeCastControl(pauseFails = true))
        player.setPlayWhenReady(false)
        player.setMediaItems(listOf(FakeItem("ep1", "Paused Start")), startIndex = 0, startPositionMs = 0L)

        player.prepare()

        assertEquals(
            listOf("dewidebug nearby pause right after the load failed: the device did not answer"),
            Breadcrumbs.snapshot().map { it.message }.filter { "right after the load" in it },
        )
    }

    @Test
    fun `seek updates position immediately and dispatches control seek off the caller thread`() {
        val queued = mutableListOf<Runnable>()
        val control = FakeCastControl()
        val player = bridge(io = Executor { queued += it })
        player.attach(control)
        player.setMediaItems(listOf(FakeItem("ep1", "Seekable")), startIndex = 0, startPositionMs = 0L)
        player.prepare()
        queued.forEach(Runnable::run)
        queued.clear()

        control.currentReading = CastReading(positionMs = 5_000L, durationMs = 120_000L, playing = true, atMs = 10_000L)
        player.pollOnce()
        assertEquals(5_000L, player.positionNow())

        player.seek(mediaItemIndex = 0, positionMs = 45_000L)
        assertEquals("position updates immediately", 45_000L, player.positionNow())
        assertFalse("seek runs on I/O executor, not caller thread", control.calls.contains("seek:45000"))

        queued.forEach(Runnable::run)
        assertTrue(control.calls.contains("seek:45000"))
    }

    @Test
    fun `an end is an end, and a failure waits at its place with its reason until play is pressed`() {
        val refusals = mutableListOf<NearbyRefusal>()
        val control = FakeCastControl()
        val player = bridge(onRefused = refusals::add)
        player.attach(control)
        player.setMediaItems(listOf(FakeItem("ep1", "Finishing")), startIndex = 0, startPositionMs = 0L)
        player.prepare()
        control.hears(player, positionMs = 119_000L)

        control.onEnded(false)
        assertEquals(Player.STATE_ENDED, player.snapshot().playbackState)
        assertFalse(player.snapshot().failed)
        assertEquals("an end is no refusal", emptyList<NearbyRefusal>(), refusals)

        player.playsFromTheApp("ep2")
        control.hears(player, positionMs = 30_000L)
        control.onEnded(true)

        val refused = player.snapshot()
        assertEquals("not an end, so nothing counts it as played", Player.STATE_READY, refused.playbackState)
        assertFalse(refused.playWhenReady)
        assertTrue(refused.failed)
        assertEquals(30_000L, player.positionNow())
        assertEquals("the receiver stopped with an error", refusals.single().reason)

        player.setPlayWhenReady(true)
        assertTrue(control.calls.last().endsWith("|30000"))
        assertFalse(player.snapshot().failed)
    }

    @Test
    fun `a device that refuses the load gets no pause after it, and the item waits at the place it was asked for`() {
        val control = FakeCastControl()
        val player = bridge()
        player.attach(control)
        control.onLoad = { control.onEnded(true) }

        player.setPlayWhenReady(true)
        player.setMediaItems(listOf(FakeItem("film", "Film")), startIndex = 0, startPositionMs = 40_000L)
        player.prepare()

        assertEquals(listOf("film"), control.loads)
        assertEquals("nothing else was sent", 1, control.calls.size)
        assertEquals(Player.STATE_READY, player.snapshot().playbackState)
        assertEquals(40_000L, player.positionNow())
    }

    @Test
    fun `one tap is one load, also for the second item on a device that is already in use`() {
        val queued = ArrayDeque<Runnable>()
        val control = FakeCastControl()
        val player = bridge(io = Executor { queued += it })
        player.attach(control)

        player.playsFromTheApp("first")
        while (queued.isNotEmpty()) queued.removeFirst().run()
        player.playsFromTheApp("second")
        while (queued.isNotEmpty()) queued.removeFirst().run()

        assertEquals(listOf("first", "second"), control.loads)
        assertEquals("and nothing but the loads was sent", 2, control.calls.size)
    }

    @Test
    fun `what the phone had loaded and paused is never sent when a chosen item follows`() {
        val queued = ArrayDeque<Runnable>()
        val control = FakeCastControl()
        val player = bridge(io = Executor { queued += it })
        player.attach(control)

        player.whileAnotherFollows {
            player.setPlayWhenReady(false)
            player.setMediaItems(listOf(FakeItem("dead", "Dead")), startIndex = 0, startPositionMs = 9_000L)
            player.prepare()
        }
        assertTrue("nothing was asked of the device", queued.isEmpty())
        assertEquals(Player.STATE_READY, player.snapshot().playbackState)
        player.playsFromTheApp("chosen", startAtMs = 71_000L)
        while (queued.isNotEmpty()) queued.removeFirst().run()

        assertEquals(listOf("chosen"), control.loads)
        assertTrue(control.calls.single().endsWith("|71000"))
    }

    @Test
    fun `what was playing on the phone waits too, and starts at its place if play is pressed after all`() {
        val control = FakeCastControl()
        val player = bridge()
        player.attach(control)

        player.whileAnotherFollows {
            player.setPlayWhenReady(true)
            player.setMediaItems(listOf(FakeItem("held", "Held")), startIndex = 0, startPositionMs = 9_000L)
            player.prepare()
        }
        assertFalse("it does not claim to play", player.snapshot().playWhenReady)
        player.seek(mediaItemIndex = 0, positionMs = 30_000L)
        assertTrue("a seek only moves the place", control.calls.isEmpty())

        player.setPlayWhenReady(true)

        assertEquals(listOf("held"), control.loads)
        assertTrue(control.calls.single().endsWith("|30000"))
    }

    @Test
    fun `a load that something newer replaced is not sent at all`() {
        val queued = ArrayDeque<Runnable>()
        val control = FakeCastControl()
        val player = bridge(io = Executor { queued += it })
        player.attach(control)

        player.playsFromTheApp("first")
        player.playsFromTheApp("second")
        while (queued.isNotEmpty()) queued.removeFirst().run()

        assertEquals(listOf("second"), control.loads)
    }

    @Test
    fun `a load replaced while its address was being made is not sent either`() {
        val queued = ArrayDeque<Runnable>()
        val control = FakeCastControl()
        var meanwhile: () -> Unit = {}
        val player = bridge(
            io = Executor { queued += it },
            urlFor = { item, _ ->
                meanwhile().also { meanwhile = {} }
                NearbyStream("http://192.168.0.5:8765/c/${item.id}/hls.m3u8", direct = false, picture = true)
            },
        )
        player.attach(control)

        player.playsFromTheApp("first")
        meanwhile = { player.playsFromTheApp("second") }
        while (queued.isNotEmpty()) queued.removeFirst().run()

        assertEquals(listOf("second"), control.loads)
    }

    @Test
    fun `an item that failed is sent again when it is asked for again`() {
        val control = FakeCastControl()
        val player = bridge()
        player.attach(control)
        player.playsFromTheApp("film")
        control.onEnded(true)

        player.setPlayWhenReady(true)

        assertEquals(listOf("film", "film"), control.loads)
    }

    @Test
    fun `an item that ended is sent again when it is taken back to its start and prepared`() {
        val control = FakeCastControl()
        val player = bridge()
        player.attach(control)
        player.playsFromTheApp("film")
        control.hears(player, positionMs = 119_000L)
        control.onEnded(false)

        player.seek(mediaItemIndex = 0, positionMs = 0L)
        player.prepare()

        assertEquals(listOf("film", "film"), control.loads)
    }

    @Test
    fun `an item that one device has is sent to the next one when that is prepared`() {
        val old = FakeCastControl()
        val new = FakeCastControl()
        val player = bridge()
        player.attach(old)
        player.playsFromTheApp("film")

        player.attach(new)
        player.prepare()

        assertEquals(listOf("film"), old.loads)
        assertEquals(listOf("film"), new.loads)
    }

    @Test
    fun `an item prepared before there was a device is sent once to the first one that comes`() {
        val control = FakeCastControl()
        val player = bridge()
        player.playsFromTheApp("film")

        player.attach(control)
        player.prepare()
        player.prepare()

        assertEquals(listOf("film"), control.loads)
    }

    @Test
    fun `an item handed over paused is told to pause and never to play`() {
        val queued = ArrayDeque<Runnable>()
        val control = FakeCastControl()
        val player = bridge(io = Executor { queued += it })
        player.attach(control)

        player.setPlayWhenReady(true)
        player.setMediaItems(listOf(FakeItem("paused", "Paused")), startIndex = 0, startPositionMs = 5_000L)
        player.prepare()
        player.setPlayWhenReady(false)
        while (queued.isNotEmpty()) queued.removeFirst().run()

        assertEquals(listOf("paused"), control.loads)
        assertEquals(listOf("pause:true"), control.calls.drop(1))
    }

    @Test
    fun `the last item's end and place are not the next one's while that is still on its way`() {
        val queued = ArrayDeque<Runnable>()
        val control = FakeCastControl()
        val player = bridge(io = Executor { queued += it })
        player.attach(control)
        player.playsFromTheApp("first")
        while (queued.isNotEmpty()) queued.removeFirst().run()
        control.hears(player, positionMs = 119_000L)

        player.playsFromTheApp("second", startAtMs = 7_000L)
        control.hears(player, positionMs = 119_500L)
        control.onEnded(false)

        assertEquals(Player.STATE_BUFFERING, player.snapshot().playbackState)
        assertEquals(7_000L, player.positionNow())
    }

    @Test
    fun `a device that can start paused is sent a paused item as paused, with nothing after it`() {
        val control = FakeCastControl(canStartPaused = true)
        val player = bridge()
        player.attach(control)
        player.setMediaItems(listOf(FakeItem("paused", "Paused")), startIndex = 0, startPositionMs = 5_000L)
        player.prepare()

        assertTrue(control.startsPaused)
        assertEquals(1, control.calls.size)

        player.setPlayWhenReady(true)
        assertEquals(listOf("pause:false"), control.calls.drop(1))
    }

    @Test
    fun `play pressed while a paused item is on its way is not lost`() {
        val control = FakeCastControl(canStartPaused = true)
        val player = bridge()
        player.attach(control)
        control.onLoad = { player.setPlayWhenReady(true) }
        player.setMediaItems(listOf(FakeItem("paused", "Paused")), startIndex = 0, startPositionMs = 5_000L)
        player.prepare()

        assertEquals(listOf("pause:false"), control.calls.drop(1))
    }

    @Test
    fun `onLost disconnects cleanly and ignores stale callbacks`() {
        val lostReasons = mutableListOf<String>()
        val volumes = mutableListOf<Int?>()
        val control = FakeCastControl(currentVolume = 60)
        val player = bridge(onLost = { lostReasons += it }, onVolumeChanged = { volumes += it })
        player.attach(control)
        player.setMediaItems(listOf(FakeItem("ep1", "Drop")), startIndex = 0, startPositionMs = 0L)
        player.prepare()

        control.onLost("TV switched off")
        assertEquals(listOf("TV switched off"), lostReasons)
        assertEquals(Player.STATE_IDLE, player.snapshot().playbackState)
        assertNull(volumes.last())

        // Stale callback after lost must not fire again
        control.onLost("second drop")
        assertEquals(1, lostReasons.size)
    }

    @Test
    fun `volume sets DLNA level and respects AirPlay volume refusal`() {
        val volumes = mutableListOf<Int?>()
        val dlna = FakeCastControl(refusal = null, currentVolume = 30)
        val player = bridge(onVolumeChanged = { volumes += it })
        player.attach(dlna)

        assertTrue(player.snapshot().supportsVolume)
        assertEquals(30, player.snapshot().volumePercent)

        player.setVolume(75)
        assertEquals(listOf("volume:75"), dlna.calls)
        assertEquals(75, volumes.last())

        val airplay = FakeCastControl(refusal = "AirPlay URL playback has no volume", currentVolume = null)
        player.attach(airplay)
        assertFalse(player.snapshot().supportsVolume)
        assertNull(player.snapshot().volumePercent)

        player.setVolume(50)
        assertTrue("AirPlay refusal prevents volume calls", airplay.calls.none { it.startsWith("volume:") })
    }

    @Test
    fun `stop and release forward to active CastControl and return to IDLE`() {
        val control = FakeCastControl()
        val player = bridge()
        player.attach(control)
        player.setMediaItems(listOf(FakeItem("ep1", "Stop Me")), startIndex = 0, startPositionMs = 0L)
        player.prepare()

        player.stop()
        assertEquals(Player.STATE_IDLE, player.snapshot().playbackState)
        assertTrue("stop" in control.calls)

        player.release()
        assertTrue("release" in control.calls)
    }

    @Test
    fun `switching items releases the previous item and ending or stopping clears relay buffers`() {
        val released = mutableListOf<String>()
        val cleared = mutableListOf<String?>()
        val control = FakeCastControl()
        val player = bridge(
            releaseItem = { released += it },
            clearBuffers = { cleared += it },
        )
        player.attach(control)
        player.setPlayWhenReady(true)
        player.setMediaItems(
            listOf(FakeItem("first", "First", durationMs = 10_000L), FakeItem("second", "Second")),
            startIndex = 0,
            startPositionMs = 0L,
        )
        player.prepare()
        control.currentReading = CastReading(positionMs = 9_500L, durationMs = 10_000L, playing = true, atMs = 10_000L)
        player.pollOnce()

        control.onEnded(false)
        assertEquals(listOf<String?>("first"), cleared)

        player.seek(mediaItemIndex = 1, positionMs = 0L)
        assertEquals(listOf("first"), released)

        player.setMediaItems(listOf(FakeItem("third", "Third")), startIndex = 0, startPositionMs = 0L)
        assertEquals(listOf("first", "second"), released)

        player.stop()
        assertEquals(listOf<String?>("first", null), cleared)
    }

    @Test
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun `NearbyCastSession defaultControlFor creates DlnaControl and AirPlayControl cleanly`() {
        val dlna = DiscoveredDevice(
            id = "dlna-1",
            name = "Kodi",
            host = "192.168.0.50",
            port = 1600,
            protocol = DiscoveredProtocol.DLNA,
            descriptionUrl = "http://192.168.0.50:1600/desc.xml",
        )
        assertTrue(NearbyCastSession.defaultControlFor(dlna, null) is DlnaControl)
        assertNull(NearbyCastSession.defaultControlFor(dlna.copy(descriptionUrl = null), null))

        val airplay = DiscoveredDevice(
            id = "ap-1",
            name = "LG TV",
            host = "192.168.0.219",
            port = 7000,
            protocol = DiscoveredProtocol.AIRPLAY,
            features = "0x7F8AD0,0xB8BCF46",
            deviceId = "AA:BB:CC:DD:EE:FF",
        )
        assertTrue(NearbyCastSession.defaultControlFor(airplay, null) is AirPlayControl)

        val chromecast = DiscoveredDevice(
            id = "cc-1",
            name = "Living Room",
            host = "192.168.0.10",
            port = 8009,
            protocol = DiscoveredProtocol.CHROMECAST,
            routeId = "route-1",
        )
        assertNull(NearbyCastSession.defaultControlFor(chromecast, null))
    }
}
