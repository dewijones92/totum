package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import com.dewijones92.totum.playback.cast.control.CastReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ATvThatTellsNoPlaceTest {

    private var clockMs = 1_000L
    private val refusals = mutableListOf<NearbyRefusal>()
    private val tv = FakeCastControl(now = { clockMs })
    private val player = bridge(onRefused = { refusals += it }, now = { clockMs }).also { it.attach(tv) }

    private fun theTvSays(placeMs: Long, lengthMs: Long? = FILM_MS) {
        tv.currentReading = CastReading(placeMs, lengthMs, playing = true, atMs = clockMs)
        player.pollOnce()
    }

    private fun playsWithoutAPlace(polls: Int, lengthMs: Long? = FILM_MS): List<Long> = List(polls) {
        theTvSays(placeMs = 0L, lengthMs)
        clockMs += 1_000L
        player.positionNow()
    }

    private fun isGivenTheNext() =
        player.setMediaItems(listOf(FakeItem("next", "Next")), startIndex = 0, startPositionMs = 0L)

    private fun jumpsTo(placeMs: Long) {
        player.seek(mediaItemIndex = 0, positionMs = placeMs)
        player.pollOnce()
    }

    private fun state() = player.snapshot().playbackState

    @Test
    fun `an item ends at its end, by the phone's own clock`() {
        player.playsFromTheApp("song")
        playsWithoutAPlace(polls = 121, lengthMs = 120_000L)

        tv.onEnded(false)

        assertEquals(Player.STATE_ENDED, state())
    }

    @Test
    fun `an item stopped halfway waits about where it was`() {
        player.playsFromTheApp("song")
        playsWithoutAPlace(polls = 61, lengthMs = 120_000L)

        tv.onEnded(false)

        assertEquals(Player.STATE_READY, state())
        assertEquals(61_000L, player.positionNow())
    }

    @Test
    fun `a film gone on with at 40 minutes never shows less, and is at 41 a minute later`() {
        player.playsFromTheApp("film", startAtMs = FORTY_MINUTES_MS)

        val shown = playsWithoutAPlace(polls = 60)

        assertTrue("$shown", shown.all { it >= FORTY_MINUTES_MS })
        assertEquals(FORTY_MINUTES_MS + 60_000L, shown.last())
    }

    @Test
    fun `after a jump to 40 minutes it never shows less, and is at 41 a minute later`() {
        player.playsFromTheApp("film")
        playsWithoutAPlace(polls = 30)
        jumpsTo(FORTY_MINUTES_MS)

        val shown = playsWithoutAPlace(polls = 60)

        assertTrue("$shown", shown.all { it >= FORTY_MINUTES_MS })
        assertEquals(FORTY_MINUTES_MS + 60_000L, shown.last())
    }

    @Test
    fun `of two jumps in a row the first one's guess, heard late, changes nothing`() {
        player.playsFromTheApp("film")
        playsWithoutAPlace(polls = 30)
        player.seek(mediaItemIndex = 0, positionMs = FORTY_MINUTES_MS)
        tv.seek(FORTY_MINUTES_MS / 2)
        player.pollOnce()
        tv.seek(FORTY_MINUTES_MS)

        val shown = playsWithoutAPlace(polls = 60)

        assertTrue("$shown", shown.all { it >= FORTY_MINUTES_MS })
        assertEquals(FORTY_MINUTES_MS + 60_000L, shown.last())
    }

    @Test
    fun `an item jumped in ends at its end`() {
        player.playsFromTheApp("song")
        playsWithoutAPlace(polls = 10, lengthMs = 120_000L)
        jumpsTo(60_000L)
        playsWithoutAPlace(polls = 61, lengthMs = 120_000L)

        tv.onEnded(false)

        assertEquals(Player.STATE_ENDED, state())
    }

    @Test
    fun `a TV that starts to tell its place late is believed from then on`() {
        player.playsFromTheApp("film", startAtMs = FORTY_MINUTES_MS)
        playsWithoutAPlace(polls = 20)

        val shown = listOf(17_000L, 18_000L).map { later ->
            theTvSays(FORTY_MINUTES_MS + later)
            clockMs += 1_000L
            player.positionNow() - FORTY_MINUTES_MS
        }

        assertEquals(listOf(18_000L, 19_000L), shown)
    }

    @Test
    fun `an item heard to its end counts as played, so one refusal after it may be passed over`() {
        player.playsFromTheApp("song")
        playsWithoutAPlace(polls = 121, lengthMs = 120_000L)
        tv.onEnded(false)
        tv.onLoad = { throw IOException("cannot play this") }

        isGivenTheNext()

        assertEquals(listOf("next" to true), refusals.map { it.mediaId to it.mayMoveOn })
    }

    @Test
    fun `an item that stops at once does not count as played, though it counts as ended`() {
        player.setMediaItems(listOf(FakeItem("live", "Live", null)), startIndex = 0, startPositionMs = 0L)
        player.prepare()
        player.setPlayWhenReady(true)
        playsWithoutAPlace(polls = 1, lengthMs = null)
        tv.onEnded(false)
        assertEquals(Player.STATE_ENDED, state())
        tv.onLoad = { throw IOException("cannot play this") }

        isGivenTheNext()

        assertEquals(listOf("next" to false), refusals.map { it.mediaId to it.mayMoveOn })
    }

    @Test
    fun `a jump there and back, before anything has moved, does not count as played`() {
        player.playsFromTheApp("film")
        playsWithoutAPlace(polls = 1)
        player.seek(mediaItemIndex = 0, positionMs = FORTY_MINUTES_MS / 4)
        tv.seek(FORTY_MINUTES_MS)
        player.pollOnce()
        tv.onLoad = { throw IOException("cannot play this") }

        isGivenTheNext()

        assertEquals(listOf("next" to false), refusals.map { it.mediaId to it.mayMoveOn })
    }

    private companion object {
        const val FILM_MS = 7_200_000L
        const val FORTY_MINUTES_MS = 2_400_000L
    }
}
