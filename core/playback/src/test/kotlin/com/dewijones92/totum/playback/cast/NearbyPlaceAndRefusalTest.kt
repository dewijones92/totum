package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class NearbyPlaceAndRefusalTest {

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

    private class PlaysFromTheBeginning(startMs: Long, private val lengthMs: Long = 3_600_000L) {
        private var clockMs = 1_000L
        val stoppedThere = mutableListOf<Boolean>()
        val missed = mutableListOf<Pair<String, Long>>()
        val control = FakeCastControl(now = { clockMs })
        val player = bridge(
            now = { clockMs },
            onStoppedThere = { stoppedThere += it },
            onStartMissed = { id, wantedMs -> missed += id to wantedMs },
        ).also {
            it.attach(control)
            it.playsFromTheApp("episode", startMs)
        }
        private var toldMs = 0L

        fun plays(seconds: Int): List<Long> = List(seconds) {
            control.currentReading = CastReading(toldMs, lengthMs, playing = true, atMs = clockMs)
            player.pollOnce()
            clockMs += 1_000L
            toldMs += 1_000L
            player.positionNow()
        }
    }

    @Test
    fun `a device that plays from the beginning does not write its place over the kept one for two minutes`() {
        val tv = PlaysFromTheBeginning(startMs = 300_000L)

        assertEquals(setOf(300_000L), tv.plays(seconds = 120).toSet())
        assertEquals("it plays, it does not load", Player.STATE_READY, tv.player.snapshot().playbackState)
        assertEquals(3_600_000L, tv.player.snapshot().durationMs)

        assertEquals("then it is believed", 123_000L, tv.plays(seconds = 3).last())
    }

    @Test
    fun `let go of, stopped or lost in those two minutes, the kept place is still there`() {
        val endings = listOf<(PlaysFromTheBeginning) -> Unit>(
            { it.player.detach() },
            { it.player.stop() },
            { it.control.onLost("gone") },
            { it.control.onEnded(false) },
        )
        endings.forEachIndexed { which, ends ->
            val tv = PlaysFromTheBeginning(startMs = 3_000_000L)
            tv.plays(seconds = 60)

            ends(tv)

            assertEquals("ending $which", 3_000_000L, tv.player.positionNow())
            assertFalse("ending $which", tv.player.snapshot().playbackState == Player.STATE_ENDED)
        }
    }

    @Test
    fun `a jump there ends the wait, and a jump the device does not make is believed after ten seconds`() {
        val tv = PlaysFromTheBeginning(startMs = 300_000L)
        tv.plays(seconds = 30)

        tv.player.seek(mediaItemIndex = 0, positionMs = 600_000L)

        assertEquals(setOf(600_000L), tv.plays(seconds = 8).toSet())
        assertEquals(43_000L, tv.plays(seconds = 5).last())
    }

    @Test
    fun `a start the device missed is told once with its place, and the words go at the next jump`() {
        val tv = PlaysFromTheBeginning(startMs = 300_000L)
        tv.plays(seconds = 10)
        tv.stoppedThere.clear()
        assertTrue("nothing is said yet", tv.missed.isEmpty())

        tv.control.onStartMissed(300_000L)

        assertEquals(listOf("episode" to 300_000L), tv.missed)
        assertEquals(emptyList<Boolean>(), tv.stoppedThere)
        tv.player.seek(mediaItemIndex = 0, positionMs = 300_000L)
        tv.player.seek(mediaItemIndex = 0, positionMs = 400_000L)
        assertEquals(listOf(false), tv.stoppedThere)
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
    fun `an address that ran out is asked for anew once from its place, and after that it is a failure`() {
        val refusals = mutableListOf<NearbyRefusal>()
        val control = FakeCastControl(whyFailed = WhyItFailed("it ran out", reason = Reason.ADDRESS_RAN_OUT))
        val player = bridge(onRefused = { refusals += it })
        player.attach(control)
        player.playsFromTheApp("one")
        control.hears(player, positionMs = 30_000L)

        control.onEnded(true)
        player.playsFromTheApp("one", startAtMs = 30_000L)
        control.onEnded(true)

        val asksAnew = NearbyRefusal("one", "it ran out", 30_000L, mayMoveOn = false, wantsANewAddress = true)
        val failed = NearbyRefusal("one", "it ran out", 30_000L, mayMoveOn = true)
        assertEquals(listOf(asksAnew, failed), refusals)
        assertFalse("it is not finished", player.snapshot().playbackState == Player.STATE_ENDED)
    }

    @Test
    fun `nothing is asked for while it is paused`() {
        val refusals = mutableListOf<NearbyRefusal>()
        val control = FakeCastControl(whyFailed = WhyItFailed("it ran out", reason = Reason.ADDRESS_RAN_OUT))
        val player = bridge(onRefused = { refusals += it })
        player.attach(control)
        player.playsFromTheApp("one")
        control.hears(player, positionMs = 30_000L)
        player.setPlayWhenReady(false)

        control.onEnded(true)
        assertEquals(listOf(false), refusals.map { it.wantsANewAddress })
        player.setPlayWhenReady(true)
        control.onEnded(true)

        assertEquals(listOf(false, true), refusals.map { it.wantsANewAddress })
    }

    @Test
    fun `a refusal is told once, and one from before the app was looking is not told`() {
        val refusals = RisingCount()

        assertEquals(listOf(false, false, true, false, false, true), listOf(3, 3, 4, 4, 0, 1).map(refusals::rose))
    }
}
