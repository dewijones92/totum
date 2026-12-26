package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.playback.cast.airplay.AirPlayControl
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Executor

class CastControlPlayerTest {

    private class FakeCastControl(
        override val format: CastFormat = CastFormat.HLS,
        private val refusal: String? = null,
        private var currentVolume: Int? = 40,
        private val pauseFails: Boolean = false,
        override val whyFailed: String? = null,
    ) : CastControl {
        val calls = mutableListOf<String>()
        val pictures = mutableListOf<Boolean>()
        val rates = mutableListOf<Float>()
        var currentReading: CastReading? = null

        override var onEnded: (failed: Boolean) -> Unit = {}
        override var onLost: (reason: String) -> Unit = {}

        override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) {
            calls += "load:$url|$contentType|$title|$startAtMs"
            pictures += picture
        }

        override fun pause(paused: Boolean) {
            if (pauseFails) throw IOException("the device did not answer")
            calls += "pause:$paused"
        }

        override fun seek(positionMs: Long) {
            calls += "seek:$positionMs"
        }

        override fun volume(percent: Int) {
            currentVolume = percent
            calls += "volume:$percent"
        }

        override fun rate(rate: Float) {
            rates += rate
        }

        override fun volumeRefusal(): String? = refusal

        override fun volumePercent(): Int? = currentVolume

        override fun stop() {
            calls += "stop"
        }

        override fun release() {
            calls += "release"
        }

        override fun reading(): CastReading? = currentReading

        override suspend fun reachable(): Boolean = true
    }

    private data class FakeItem(val id: String, val title: String, val durationMs: Long? = 120_000L)

    private val directExecutor = Executor { it.run() }

    private fun bridge(
        urlFor: (FakeItem, CastControl) -> NearbyStream? = { item, _ ->
            NearbyStream("http://192.168.0.5:8765/c/${item.id}/hls.m3u8", direct = false, picture = true)
        },
        now: () -> Long = { 10_000L },
        io: Executor = directExecutor,
        onStateChanged: () -> Unit = {},
        onLost: (String) -> Unit = {},
        onVolumeChanged: (Int?) -> Unit = {},
        onLoadFailed: (String, String) -> Unit = { _, _ -> },
    ): CastControlBridge<FakeItem> = CastControlBridge(
        itemMeta = { NearbyItemMeta(it.id, it.title, it.durationMs) },
        urlFor = urlFor,
        onStateChanged = onStateChanged,
        onLost = onLost,
        onVolumeChanged = onVolumeChanged,
        onLoadFailed = onLoadFailed,
        now = now,
        io = io,
        scheduler = null,
    )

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
        val failures = mutableListOf<String>()
        val control = FakeCastControl(whyFailed = "the TV cannot show this picture")
        val player = bridge(onLoadFailed = { _, why -> failures += why })
        player.attach(control)
        player.setMediaItems(listOf(FakeItem("ep1", "Episode 1")), startIndex = 0, startPositionMs = 0L)
        player.prepare()

        control.onEnded(true)

        assertEquals(listOf("the TV cannot show this picture"), failures)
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
    fun `onEnded maps clean end and failure end to STATE_ENDED`() {
        val failures = mutableListOf<Pair<String, String>>()
        val control = FakeCastControl()
        val player = bridge(onLoadFailed = { id, why -> failures += id to why })
        player.attach(control)
        player.setMediaItems(listOf(FakeItem("ep1", "Finishing")), startIndex = 0, startPositionMs = 0L)
        player.prepare()

        control.onEnded(false)
        assertEquals(Player.STATE_ENDED, player.snapshot().playbackState)
        assertFalse(player.snapshot().failed)
        assertTrue(failures.isEmpty())

        player.prepare()
        control.onEnded(true)
        assertEquals(Player.STATE_ENDED, player.snapshot().playbackState)
        assertTrue(player.snapshot().failed)
        assertEquals(1, failures.size)
        assertEquals("ep1", failures.single().first)
    }

    private fun CastControlBridge<FakeItem>.playsFromTheApp(id: String) {
        setMediaItems(listOf(FakeItem(id, id)), startIndex = 0, startPositionMs = 0L)
        prepare()
        setPlayWhenReady(true)
    }

    private val FakeCastControl.loads: List<String>
        get() = calls.filter { it.startsWith("load:") }.map { it.substringAfter("/c/").substringBefore("/") }

    @Test
    fun `one tap is one load, also for the second item on a device that is already in use`() {
        val queued = ArrayDeque<Runnable>()
        val control = FakeCastControl()
        val player = bridge(io = Executor { queued += it })
        player.attach(control)

        listOf("first", "second").forEach { id ->
            player.playsFromTheApp(id)
            while (queued.isNotEmpty()) queued.removeFirst().run()
        }

        assertEquals(listOf("first", "second"), control.loads)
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

        player.prepare()

        assertEquals(listOf("film", "film"), control.loads)
    }

    @Test
    fun `an item that ended is sent again when it is taken back to its start and prepared`() {
        val control = FakeCastControl()
        val player = bridge()
        player.attach(control)
        player.playsFromTheApp("film")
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

    private fun playingFrom(
        startMs: Long,
        reachedMs: Long,
        clock: () -> Long,
    ): Pair<CastControlBridge<FakeItem>, FakeCastControl> {
        val control = FakeCastControl()
        val player = bridge(now = clock)
        player.attach(control)
        player.setPlayWhenReady(true)
        player.setMediaItems(listOf(FakeItem("ep1", "Episode 1")), startIndex = 0, startPositionMs = startMs)
        player.prepare()
        control.currentReading = CastReading(reachedMs, 300_000L, playing = true, atMs = clock())
        player.pollOnce()
        return player to control
    }

    @Test
    fun `letting go of a device keeps the place it had reached`() {
        var clockMs = 1_000L
        val (player, _) = playingFrom(15_000L, 60_000L) { clockMs }
        clockMs = 1_500L

        player.detach()

        assertEquals(60_500L, player.positionNow())
    }

    @Test
    fun `a device that goes silent leaves the last place it told, with no time added`() {
        var clockMs = 1_000L
        val (player, control) = playingFrom(15_000L, 60_000L) { clockMs }
        clockMs = 31_000L

        control.onLost("the TV stopped answering")

        assertEquals(60_000L, player.positionNow())
    }

    @Test
    fun `the same device chosen again is sent the item again, from the place it had reached`() {
        val (player, _) = playingFrom(15_000L, 60_000L) { 1_000L }
        val again = FakeCastControl()

        player.attach(again)
        player.prepare()

        assertTrue(again.calls.toString(), again.calls.single().endsWith("|Episode 1|60000"))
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
