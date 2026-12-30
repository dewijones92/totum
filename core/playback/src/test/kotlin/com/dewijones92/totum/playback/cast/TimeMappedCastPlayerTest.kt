package com.dewijones92.totum.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.playback.Ticker
import com.dewijones92.totum.playback.Unanswered
import com.dewijones92.totum.playback.stubPlayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class TimeMappedCastPlayerTest {

    private var tvPositionMs = 0L
    private var playing = true
    private var hasNext = false
    private val calls = mutableListOf<String>()
    private val listeners = mutableListOf<Player.Listener>()
    private val waiting = mutableListOf<Runnable>()
    private val ticker = object : Ticker {
        override fun later(task: Runnable, delayMs: Long) {
            waiting += task
        }

        override fun cancel(task: Runnable) {
            waiting -= task
        }
    }

    private val tv = stubPlayer { method, args ->
        when (method) {
            "getCurrentMediaItem" -> MediaItem.Builder().setMediaId("episode").build()
            "getCurrentPosition", "getContentPosition" -> tvPositionMs
            "getDuration", "getContentDuration" -> 300_000L
            "isPlaying" -> playing
            "hasNextMediaItem" -> hasNext
            "addListener" -> listeners.add(args.single() as Player.Listener)
            "removeListener" -> listeners.remove(args.single() as Player.Listener)
            "seekTo", "seekToNextMediaItem", "stop" -> calls.add(method + args)
            else -> Unanswered
        }
    }

    private val cut = CastTimeline(cuts = true) { 600_000_000L }.apply {
        anchor(tvUs = 0, sourceUs = 0)
        anchor(tvUs = 100_000_000, sourceUs = 200_000_000)
    }

    private fun castOf(timeline: CastTimeline?) = TimeMappedCastPlayer(tv, { timeline }, ticker)

    private fun halfASecondPasses() {
        val due = waiting.toList()
        waiting.clear()
        due.forEach(Runnable::run)
    }

    @Test
    fun `an item with its silences cut reports the length and place of the whole item, not the TV's`() {
        val cast: Player = castOf(cut)
        tvPositionMs = 100_000

        assertEquals(600_000L, cast.duration)
        assertEquals(600_000L, cast.contentDuration)
        assertEquals(200_000L, cast.currentPosition)
        assertEquals(200_000L, cast.contentPosition)
    }

    @Test
    fun `an uncut item, or one with no timeline, reports what the TV reports`() {
        tvPositionMs = 100_000
        listOf(CastTimeline(cuts = false) { 600_000_000L }, null).forEach { timeline ->
            val cast: Player = castOf(timeline)

            assertEquals(300_000L, cast.duration)
            assertEquals(100_000L, cast.currentPosition)
        }
    }

    @Test
    fun `a cut item whose own length is unknown falls back to the TV's`() {
        val cast: Player = castOf(CastTimeline(cuts = true) { 0L })

        assertEquals(300_000L, cast.duration)
    }

    @Test
    fun `a seek to a place in the item lands at that place on the TV`() {
        val cast = castOf(cut)

        cast.seekTo(200_000L)
        cast.seekTo(0, 200_000L)
        cast.seekTo(1, 5_000L)

        assertEquals("a start in the next item is not mapped", listOf("[100000]", "[0, 100000]", "[1, 5000]"), seeks())
    }

    private fun seeks() = calls.filter { it.startsWith("seekTo[") }.map { it.removePrefix("seekTo") }

    @Test
    fun `where the cut sound ends the TV is moved on, once`() {
        hasNext = true
        castOf(cut)
        cut.ended(tvUs = 250_000_000)

        tvPositionMs = 249_000
        halfASecondPasses()
        assertTrue("not yet: $calls", calls.isEmpty())

        tvPositionMs = 249_900
        halfASecondPasses()
        halfASecondPasses()
        assertEquals(listOf("seekToNextMediaItem[]"), calls)
    }

    @Test
    fun `with nothing next on the TV it is stopped, so the queue moves on`() {
        castOf(cut)
        cut.ended(tvUs = 250_000_000)
        tvPositionMs = 250_000

        halfASecondPasses()

        assertEquals(listOf("stop[]"), calls)
    }

    @Test
    fun `the same item played again is moved on at its end again`() {
        castOf(cut)
        cut.ended(tvUs = 250_000_000)
        tvPositionMs = 250_000
        halfASecondPasses()

        tvPositionMs = 1_000
        halfASecondPasses()
        tvPositionMs = 250_000
        halfASecondPasses()

        assertEquals(listOf("stop[]", "stop[]"), calls)
    }

    @Test
    fun `nothing is watched while paused, or after the cast is let go`() {
        val cast = castOf(cut)
        val watcher = listeners.single()

        playing = false
        watcher.onIsPlayingChanged(false)
        assertTrue(waiting.isEmpty())

        playing = true
        watcher.onIsPlayingChanged(true)
        assertEquals(1, waiting.size)

        cast.stopWatching()
        assertTrue(waiting.isEmpty() && listeners.isEmpty())
    }

    @Test
    fun `what is seen to in another way when it is to play is not told to the TV as well`() {
        val told = mutableListOf<String>()
        val player = stubPlayer { method, args -> told.add(method + args).let { Unanswered } }
        val cast = TimeMappedCastPlayer(player, { null }, ticker)
        var sentAgain = true
        cast.beforeItPlays = { sentAgain }
        told.clear()

        cast.play()
        cast.playWhenReady = true
        assertEquals(emptyList<String>(), told)

        cast.playWhenReady = false
        sentAgain = false
        cast.play()
        assertEquals(listOf("setPlayWhenReady[false]", "play[]"), told)
    }

    @Test
    fun `the item that waits here since the link broke is where the TV is now`() {
        val cast = castOf(null)
        val has = OnTheTv("episode", atMs = 160_000, isPlaying = true)

        assertEquals(160_000L, cast.placeOf(has, "episode"))
        assertEquals("paused there", 160_000L, cast.placeOf(has.copy(isPlaying = false), "episode"))
    }

    @Test
    fun `the place here stays when the TV has another item or none, and when nothing waits here`() {
        val cast = castOf(null)
        val has = OnTheTv("episode", atMs = 160_000, isPlaying = true)

        assertEquals(null, cast.placeOf(null, "episode"))
        assertEquals(null, cast.placeOf(has.copy(itemId = null), "episode"))
        assertEquals(null, cast.placeOf(has, "another"))
        assertEquals(null, cast.placeOf(has, null))
    }

    @Test
    fun `an item that was played here since its device went away waits no more, also when it is paused again`() {
        val waits = OnlyWaitsHere()
        waits.since("episode")
        waits.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertEquals("episode", waits.itemId)

        waits.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        waits.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)

        assertEquals(null, waits.itemId)
    }

    @Test
    fun `an item waits here while it is loaded anew, and not once another one is`() {
        val waits = OnlyWaitsHere()
        waits.since("episode")
        fun loaded(id: String) = waits.onMediaItemTransition(
            MediaItem.Builder().setMediaId(id).build(),
            Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED,
        )

        loaded("episode")
        assertEquals("episode", waits.itemId)
        loaded("another")
        loaded("episode")

        assertEquals(null, waits.itemId)
    }

    @Test
    fun `the times of a stream with cut silences are still known after its server has let go of it`() {
        var served: CastTimeline? = cut
        val cast = TimeMappedCastPlayer(tv, { served }, ticker)
        tvPositionMs = 100_000
        assertEquals(200_000L, cast.currentPosition)
        served = null

        assertEquals(240_000L, cast.placeOf(OnTheTv("episode", atMs = 120_000, isPlaying = true), "episode"))
    }
}
