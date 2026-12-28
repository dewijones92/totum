package com.dewijones92.totum.playback.cast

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
    private val looked = mutableListOf<Pair<String, Long>>()
    private var held: MediaItem? = film
    private var positionMs = 42_000L
    private var plays = false
    private var answer: String? = "720p"
    private val never = object : Ticker {
        override fun later(task: Runnable, delayMs: Long) = Unit
        override fun cancel(task: Runnable) = Unit
    }
    private val player = stubPlayer { method, args ->
        when (method) {
            "getCurrentMediaItem", "getMediaItemAt" -> held
            "getMediaItemCount" -> if (held == null) 0 else 1
            "getCurrentPosition" -> positionMs
            "getPlayWhenReady" -> plays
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
        ticker = never,
        anotherWay = { id, then ->
            asked += id
            then(answer)
        },
        lookAtTheSource = { id, atMs -> looked += id to atMs },
    )

    @Test
    fun `it goes again from its place, still paused, also when the TV holds nothing any more`() {
        watch.onPlaybackStateChanged(Player.STATE_BUFFERING)
        held = null
        positionMs = 0

        watch.refused("104")

        assertEquals(listOf("film"), asked)
        assertEquals(listOf("[film] at 0 from 42000", "play=false", "prepare"), told)
    }

    @Test
    fun `where there is no other way nothing is sent, and it is asked once for each try`() {
        answer = null
        watch.onPlaybackStateChanged(Player.STATE_BUFFERING)

        watch.refused("104")
        watch.refused("905")

        assertEquals(listOf("film"), asked)
        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun `an error after it has played is no refusal`() {
        watch.onPlaybackStateChanged(Player.STATE_BUFFERING)
        watch.onPlaybackStateChanged(Player.STATE_READY)
        watch.onPlaybackStateChanged(Player.STATE_BUFFERING)

        watch.refused("104")

        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `when another item is on by then, the answer comes too late`() {
        watch.onPlaybackStateChanged(Player.STATE_BUFFERING)
        held = MediaItem.Builder().setMediaId("next").build()

        watch.refused("104")

        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun `an error on the way that cannot be a refusal is looked for at the source, from its place`() {
        plays = true
        watch.onPlaybackStateChanged(Player.STATE_BUFFERING)
        watch.onPlaybackStateChanged(Player.STATE_READY)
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
        watch.onPlaybackStateChanged(Player.STATE_BUFFERING)
        watch.refused("104")
        assertEquals(listOf("film" to 42_000L), looked)

        plays = false
        watch.onPlaybackStateChanged(Player.STATE_BUFFERING)
        watch.broke("301")

        assertEquals(1, looked.size)
    }
}
