package com.dewijones92.totum.playback.cast

import androidx.media3.common.C
import androidx.media3.common.FlagSet
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.dewijones92.totum.playback.Ticker
import com.dewijones92.totum.playback.Unanswered
import com.dewijones92.totum.playback.stubPlayer
import org.junit.Assert.assertEquals
import org.junit.Test

class ARefusedCastIsSentAnotherWayTest {

    private val film = MediaItem.Builder().setMediaId("film").build()
    private val told = mutableListOf<String>()
    private val asked = mutableListOf<String>()
    private val looks = mutableListOf<Pair<String, () -> CastStepDownWatch.Wanted>>()
    private val looked get() = looks.map { (id, now) -> id to now().atMs }
    private var held: MediaItem? = film
    private var positionMs = 42_000L
    private var plays = false
    private var answer: String? = "720p"
    private var answersLater: MutableList<() -> Unit>? = null
    private var state = Player.STATE_IDLE
    private val due = mutableListOf<Runnable>()
    private val ticker = object : Ticker {
        override fun later(task: Runnable, delayMs: Long) {
            due += task
        }

        override fun cancel(task: Runnable) {
            due -= task
        }
    }
    private val player = stubPlayer { method, args ->
        when (method) {
            "getCurrentMediaItem", "getMediaItemAt" -> held
            "getMediaItemCount" -> if (held == null) 0 else 1
            "getCurrentPosition" -> positionMs
            "getPlayWhenReady" -> plays
            "getPlaybackState" -> state
            "setMediaItems" -> {
                val ids = (args[0] as List<*>).map { (it as MediaItem).mediaId }
                told += "$ids at ${args[1]} from ${args[2]}"
                null
            }
            "setPlayWhenReady" -> {
                told += "play=${args[0]}"
                null
            }
            "prepare" -> {
                told += method
                null
            }
            else -> Unanswered
        }
    }
    private val watch = CastStepDownWatch(
        player,
        stepDownFor = { null },
        sentItem = { film },
        ticker = ticker,
        anotherWay = { id, then ->
            asked += id
            answersLater?.add { then(answer) } ?: then(answer)
        },
        lookAtTheSource = { id, now -> looks += id to now },
    )

    private fun becomes(new: Int) {
        state = new
        watch.onPlaybackStateChanged(new)
    }

    private fun jumpsTo(toMs: Long) {
        fun at(ms: Long) = Player.PositionInfo(null, 0, film, null, 0, ms, ms, C.INDEX_UNSET, C.INDEX_UNSET)
        watch.onPositionDiscontinuity(at(positionMs), at(toMs), Player.DISCONTINUITY_REASON_SEEK)
    }

    private fun theClockTicks() = due.toList().also { due.clear() }.forEach(Runnable::run)

    @Test
    fun `it goes again from its place, still paused, also when the TV holds nothing any more`() {
        becomes(Player.STATE_BUFFERING)
        held = null
        positionMs = 0

        watch.refused("104")

        assertEquals(listOf("film"), asked)
        assertEquals(listOf("[film] at 0 from 42000", "play=false", "prepare"), told)
    }

    @Test
    fun `a jump and a pause while another way is looked up are kept`() {
        val answers = mutableListOf<() -> Unit>().also { answersLater = it }
        plays = true
        becomes(Player.STATE_BUFFERING)
        watch.refused("104")

        jumpsTo(90_000)
        watch.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        answers.single().invoke()

        assertEquals(listOf("[film] at 0 from 90000", "play=false", "prepare"), told)
    }

    @Test
    fun `a TV that says its error twice loses neither the place nor the jump`() {
        val answers = mutableListOf<() -> Unit>().also { answersLater = it }
        plays = true
        becomes(Player.STATE_BUFFERING)
        watch.refused("104")
        jumpsTo(90_000)
        positionMs = 0

        watch.refused("905")
        assertEquals(listOf("film" to 90_000L), looked)
        answers.single().invoke()

        assertEquals(listOf("[film] at 0 from 90000", "play=true", "prepare"), told)
    }

    @Test
    fun `without another way it is looked for at the source from where the person jumped to`() {
        val answers = mutableListOf<() -> Unit>().also { answersLater = it }
        answer = null
        plays = true
        becomes(Player.STATE_BUFFERING)
        watch.refused("104")

        jumpsTo(90_000)
        answers.single().invoke()
        assertEquals(listOf("film" to 90_000L), looked)

        jumpsTo(95_000)
        assertEquals("the source has not answered yet", listOf("film" to 95_000L), looked)
        assertEquals(listOf(true), looks.map { it.second().playing })
        watch.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        assertEquals("nor when it is paused", listOf(false), looks.map { it.second().playing })
    }

    @Test
    fun `a pause while another way is looked up still gets a new address, and the app hears that it is paused`() {
        val answers = mutableListOf<() -> Unit>().also { answersLater = it }
        answer = null
        plays = true
        becomes(Player.STATE_BUFFERING)
        watch.refused("104")

        watch.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        answers.single().invoke()

        val told = looks.map { (id, now) -> now().withANewAddress(id, "it ran out") }
        val paused = NearbyRefusal("film", "it ran out", 42_000, false, wantsANewAddress = true, isPaused = true)
        assertEquals(listOf(paused), told)
    }

    @Test
    fun `where there is no other way nothing is sent, and it is asked once for each try`() {
        answer = null
        becomes(Player.STATE_BUFFERING)

        watch.refused("104")
        watch.refused("905")

        assertEquals(listOf("film"), asked)
        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun `an error after it has played is no refusal`() {
        becomes(Player.STATE_BUFFERING)
        becomes(Player.STATE_READY)
        positionMs = 43_000
        becomes(Player.STATE_BUFFERING)

        watch.refused("104")

        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `a TV that is ready but has not moved on has not played, so its refusal is one`() {
        plays = true
        becomes(Player.STATE_BUFFERING)
        becomes(Player.STATE_READY)
        theClockTicks()
        positionMs = 0
        theClockTicks()

        watch.refused("104")

        assertEquals(listOf("film"), asked)
        assertEquals(listOf("[film] at 0 from 42000", "play=true", "prepare"), told)
    }

    @Test
    fun `it has played once its place moves on, also when that is after a pause, and then nothing looks any more`() {
        becomes(Player.STATE_BUFFERING)
        becomes(Player.STATE_READY)
        assertEquals("nothing looks while it is paused", 0, due.size)
        plays = true
        watch.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        positionMs = 44_000
        theClockTicks()
        positionMs = 0

        watch.refused("104")

        assertEquals(emptyList<String>(), asked)
        assertEquals(0, due.size)
    }

    @Test
    fun `an item chosen while the one before still buffers is walked too, though the player says nothing new`() {
        becomes(Player.STATE_BUFFERING)
        val next = MediaItem.Builder().setMediaId("next").build()
        held = next
        positionMs = 7_000
        watch.onMediaItemTransition(next, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)

        watch.refused("104")

        assertEquals(listOf("next"), asked)
        assertEquals(listOf("[next] at 0 from 7000", "play=false", "prepare"), told)
    }

    @Test
    fun `when another item is on by then, the answer comes too late`() {
        becomes(Player.STATE_BUFFERING)
        held = MediaItem.Builder().setMediaId("next").build()

        watch.refused("104")

        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun `an error on the way that cannot be a refusal is looked for at the source, from its place`() {
        plays = true
        becomes(Player.STATE_BUFFERING)
        becomes(Player.STATE_READY)
        positionMs = 60_000
        watch.onEvents(player, Player.Events(FlagSet.Builder().build()))
        positionMs = 0

        watch.broke("301")
        watch.refused("104")

        assertEquals(listOf("film" to 60_000L, "film" to 60_000L), looked)
        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun `so is a refusal with no other way, and nothing is while it is paused`() {
        answer = null
        plays = true
        becomes(Player.STATE_BUFFERING)
        watch.refused("104")
        assertEquals(listOf("film" to 42_000L), looked)

        plays = false
        becomes(Player.STATE_BUFFERING)
        watch.broke("301")

        assertEquals(1, looked.size)
    }

    @Test
    fun `one that has played is sent once more for its sound, and refused then it goes another way from there`() {
        plays = true
        becomes(Player.STATE_BUFFERING)
        becomes(Player.STATE_READY)
        positionMs = 60_000
        theClockTicks()

        watch.sendOnceMore("film", plays = null)
        assertEquals(listOf("[film] at 0 from 60000", "play=true", "prepare"), told)

        told.clear()
        positionMs = 0
        watch.refused("104")

        assertEquals(listOf("film"), asked)
        assertEquals(listOf("[film] at 0 from 60000", "play=true", "prepare"), told)
    }
}
