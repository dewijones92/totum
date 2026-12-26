package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import com.dewijones92.totum.playback.cast.control.CastReading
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

    private fun afterAStopOnATvThatTellsNoPlace(playedMs: Long): CastControlBridge<FakeItem> {
        var clockMs = 1_000L
        val control = FakeCastControl()
        val player = bridge(now = { clockMs })
        player.attach(control)
        player.playsFromTheApp("film")
        repeat((playedMs / 1_000L).toInt() + 1) {
            control.currentReading = CastReading(0L, 120_000L, playing = true, atMs = clockMs)
            player.pollOnce()
            clockMs += 1_000L
        }
        control.onEnded(false)
        return player
    }

    @Test
    fun `a TV that never tells a place ends an item at its end, by the phone's own clock`() {
        assertEquals(Player.STATE_ENDED, afterAStopOnATvThatTellsNoPlace(120_000L).snapshot().playbackState)
    }

    @Test
    fun `a TV that never tells a place and is stopped halfway waits about where it was`() {
        val player = afterAStopOnATvThatTellsNoPlace(60_000L)

        assertEquals(Player.STATE_READY, player.snapshot().playbackState)
        assertEquals(61_000L, player.positionNow())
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
}
