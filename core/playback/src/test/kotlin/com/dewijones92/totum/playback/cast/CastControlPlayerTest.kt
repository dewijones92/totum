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
    ) : CastControl {
        val calls = mutableListOf<String>()
        val pictures = mutableListOf<Boolean>()
        var currentReading: CastReading? = null
        var onLoad: () -> Unit = {}

        override var onEnded: (failed: Boolean) -> Unit = {}
        override var onLost: (reason: String) -> Unit = {}

        override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) {
            calls += "load:$url|$contentType|$title|$startAtMs"
            pictures += picture
            onLoad()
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
        onLoadFailed: (String, String?) -> Unit = { _, _ -> },
        onStoppedThere: (Boolean) -> Unit = {},
        onRefused: (NearbyRefusal) -> Unit = {},
        endsAtMs: (String) -> Long? = { null },
    ): CastControlBridge<FakeItem> = CastControlBridge(
        itemMeta = { NearbyItemMeta(it.id, it.title, it.durationMs) },
        urlFor = urlFor,
        onStateChanged = onStateChanged,
        onLost = onLost,
        onVolumeChanged = onVolumeChanged,
        onLoadFailed = onLoadFailed,
        onStoppedThere = onStoppedThere,
        onRefused = onRefused,
        endsAtMs = endsAtMs,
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
    fun `an end is an end, and a failure waits at its place with its reason until play is pressed`() {
        val failures = mutableListOf<String?>()
        val control = FakeCastControl()
        val player = bridge(onLoadFailed = { _, why -> failures += why })
        player.attach(control)
        player.setMediaItems(listOf(FakeItem("ep1", "Finishing")), startIndex = 0, startPositionMs = 0L)
        player.prepare()
        control.hears(player, positionMs = 119_000L)

        control.onEnded(false)
        assertEquals(Player.STATE_ENDED, player.snapshot().playbackState)
        assertFalse(player.snapshot().failed)
        assertEquals("the load took the last reason away, and there is no new one", listOf(null), failures)

        player.playsFromTheApp("ep2")
        control.hears(player, positionMs = 30_000L)
        control.onEnded(true)

        val refused = player.snapshot()
        assertEquals("not an end, so nothing counts it as played", Player.STATE_READY, refused.playbackState)
        assertFalse(refused.playWhenReady)
        assertTrue(refused.failed)
        assertEquals(30_000L, player.positionNow())
        assertEquals(listOf(null, null, "the receiver stopped with an error"), failures)

        player.setPlayWhenReady(true)
        assertTrue(control.calls.last().endsWith("|30000"))
        assertNull(failures.last())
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

    private fun FakeCastControl.hears(
        player: CastControlBridge<FakeItem>,
        positionMs: Long,
        durationMs: Long? = 120_000L,
    ) {
        currentReading = CastReading(positionMs, durationMs, playing = true, atMs = 10_000L)
        player.pollOnce()
    }

    private fun CastControlBridge<FakeItem>.playsFromTheApp(id: String, startAtMs: Long = 0L) {
        setMediaItems(listOf(FakeItem(id, id)), startIndex = 0, startPositionMs = startAtMs)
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
    fun `a stop far from the end is not an end, and play goes on from there`() {
        val stopped = mutableListOf<Boolean>()
        val control = FakeCastControl()
        val player = bridge(onStoppedThere = { stopped += it })
        player.attach(control)
        player.playsFromTheApp("film")
        control.hears(player, positionMs = 60_000L)

        control.onEnded(false)

        assertEquals(Player.STATE_READY, player.snapshot().playbackState)
        assertFalse(player.snapshot().playWhenReady)
        assertEquals(60_000L, player.positionNow())
        assertEquals(listOf(false, true), stopped)

        player.setPlayWhenReady(true)
        assertTrue(control.calls.last().endsWith("|60000"))
        assertEquals("the words go away when it plays again", listOf(false, true, false), stopped)
    }

    @Test
    fun `an end is one where the cut sound ends on the TV, though the item is longer`() {
        val control = FakeCastControl()
        val player = bridge(endsAtMs = { 90_000L })
        player.attach(control)
        player.playsFromTheApp("episode")
        control.hears(player, positionMs = 89_000L, durationMs = null)

        control.onEnded(false)

        assertEquals(Player.STATE_ENDED, player.snapshot().playbackState)
    }

    @Test
    fun `with only a promised length, a stop in its first half is a stop and one after it is an end`() {
        fun stateAfterAStopAt(positionMs: Long): Int {
            val control = FakeCastControl()
            val player = bridge()
            player.attach(control)
            player.playsFromTheApp("episode")
            control.hears(player, positionMs, durationMs = null)
            control.onEnded(false)
            return player.snapshot().playbackState
        }

        assertEquals(Player.STATE_READY, stateAfterAStopAt(20_000L))
        assertEquals(Player.STATE_ENDED, stateAfterAStopAt(100_000L))
    }

    @Test
    fun `a stop of something without a length counts as its end, so nothing is stuck`() {
        listOf(null, 0L).forEach { length ->
            val control = FakeCastControl()
            val player = bridge()
            player.attach(control)
            player.setMediaItems(listOf(FakeItem("live", "Live", length)), startIndex = 0, startPositionMs = 0L)
            player.prepare()
            player.setPlayWhenReady(true)
            control.hears(player, positionMs = 600_000L, durationMs = length)

            control.onEnded(false)

            assertEquals("length $length", Player.STATE_ENDED, player.snapshot().playbackState)
        }
    }

    @Test
    fun `a stop within ten seconds of the end is the end, one before that is not`() {
        fun stateAfterAStopAt(positionMs: Long): Int {
            val control = FakeCastControl()
            val player = bridge()
            player.attach(control)
            player.playsFromTheApp("film")
            control.hears(player, positionMs)
            control.onEnded(false)
            return player.snapshot().playbackState
        }

        assertEquals(Player.STATE_ENDED, stateAfterAStopAt(110_000L))
        assertEquals(Player.STATE_READY, stateAfterAStopAt(109_000L))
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
    fun `a device that says 0 before it has jumped to the start does not take the place away`() {
        val (player, _) = playingFrom(startMs = 40_000L, reachedMs = 0L) { 1_000L }

        assertEquals("the phone shows where it is going", 40_000L, player.positionNow())
        player.detach()

        assertEquals(40_000L, player.positionNow())
    }

    @Test
    fun `a device that never jumps to the start is believed after a while`() {
        var clockMs = 1_000L
        val (player, control) = playingFrom(startMs = 40_000L, reachedMs = 0L) { clockMs }
        clockMs = 12_000L
        control.currentReading = CastReading(11_000L, 300_000L, playing = true, atMs = clockMs)
        player.pollOnce()

        assertEquals(11_000L, player.positionNow())
    }

    @Test
    fun `an item stopped long after the last word from the device waits where that word was`() {
        var clockMs = 1_000L
        val (player, control) = playingFrom(startMs = 0L, reachedMs = 60_000L) { clockMs }
        clockMs = 600_000L

        control.onEnded(false)

        assertEquals("not counted as played", Player.STATE_READY, player.snapshot().playbackState)
        assertEquals("a few seconds are added at most", 65_000L, player.positionNow())
    }

    @Test
    fun `an item that had finished on the device has its end as its place and does not start on the phone`() {
        val (player, control) = playingFrom(startMs = 0L, reachedMs = 299_000L) { 1_000L }
        control.onEnded(false)
        assertEquals(Player.STATE_ENDED, player.snapshot().playbackState)

        player.detach()

        assertEquals(300_000L, player.positionNow())
        assertFalse(player.snapshot().playWhenReady)
    }

    private fun CastControlBridge<FakeItem>.isGiven(id: String) =
        setMediaItems(listOf(FakeItem(id, id)), startIndex = 0, startPositionMs = 0L)

    @Test
    fun `the first item of a connection that fails waits, for then it is the device`() {
        val refusals = mutableListOf<NearbyRefusal>()
        val control = FakeCastControl()
        val player = bridge(onRefused = { refusals += it })
        player.attach(control)
        player.setPlayWhenReady(true)
        player.isGiven("one")
        control.onLoad = { throw IOException("cannot play this") }

        player.prepare()

        assertEquals(listOf(NearbyRefusal("one", "cannot play this", 0L, mayMoveOn = false)), refusals)
        assertFalse(player.snapshot().playWhenReady)
    }

    @Test
    fun `after something has played one failure may be passed over, and a second in a row waits`() {
        val refusals = mutableListOf<NearbyRefusal>()
        val control = FakeCastControl()
        val player = bridge(onRefused = { refusals += it })
        player.attach(control)
        player.playsFromTheApp("one")
        control.hears(player, positionMs = 30_000L)
        control.onLoad = { throw IOException("cannot play this") }

        player.isGiven("two")
        control.onLoad = {}
        player.playsFromTheApp("three")
        control.onEnded(true)

        assertEquals(listOf("two" to true, "three" to false), refusals.map { it.mediaId to it.mayMoveOn })
        player.playsFromTheApp("four")
        control.hears(player, positionMs = 30_000L)
        control.onEnded(true)

        assertEquals("four played, so the count starts again", true, refusals.last().mayMoveOn)
        assertEquals("its place is kept", 30_000L, refusals.last().atMs)
    }

    @Test
    fun `something paused that fails is not passed over, and a stop on the device is not a failure`() {
        val refusals = mutableListOf<NearbyRefusal>()
        val control = FakeCastControl()
        val player = bridge(onRefused = { refusals += it })
        player.attach(control)
        player.playsFromTheApp("one")
        control.hears(player, positionMs = 30_000L)
        control.onEnded(false)
        assertEquals(emptyList<NearbyRefusal>(), refusals)

        player.playsFromTheApp("two")
        control.hears(player, positionMs = 30_000L)
        player.setPlayWhenReady(false)
        control.onEnded(true)

        assertEquals(listOf("two" to false), refusals.map { it.mediaId to it.mayMoveOn })
    }

    @Test
    fun `a refusal is told once, and one from before the app was looking is not told`() {
        val refusals = RisingCount()

        assertEquals(listOf(false, false, true, false, false, true), listOf(3, 3, 4, 4, 0, 1).map(refusals::rose))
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
