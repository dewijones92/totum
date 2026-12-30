package com.dewijones92.totum.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.domain.sending.Comes
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.Ticker
import com.dewijones92.totum.playback.Unanswered
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.stubPlayer
import org.junit.Assert.assertEquals
import org.junit.Test

/** The Wi-Fi is gone when a paused TV is played on after a change: there is no address, so what it holds stays. */
@OptIn(UnstableApi::class)
class APlayWithNoAddressIsSentOnceTest {

    private val told = mutableListOf<String>()
    private var wantsToPlay = false
    private val ticker = object : Ticker {
        override fun later(task: Runnable, delayMs: Long) = Unit
        override fun cancel(task: Runnable) = Unit
    }
    private val tv = stubPlayer { method, args ->
        when (method) {
            "getCurrentMediaItem", "getMediaItemAt" -> MediaItem.Builder().setMediaId("talk").build()
            "getMediaItemCount" -> 1
            "getCurrentPosition" -> 42_000L
            "getPlayWhenReady" -> wantsToPlay
            "setPlayWhenReady" -> {
                wantsToPlay = args.single() as Boolean
                told += "play=$wantsToPlay"
                null
            }
            "setMediaItems" -> {
                told += "sent from ${args[2]}"
                null
            }
            "play", "prepare" -> {
                told += method
                null
            }
            else -> Unanswered
        }
    }
    private val player = TimeMappedCastPlayer(tv, { null }, ticker)
    private val watch = CastStepDownWatch(player, stepDownFor = { null }, ticker = ticker)
    private val held = object : WhatIsHeld {
        override fun of(mediaId: String) = Held.MadeHere(MadeWith(SoundSettings()))
        override fun wantedNow(mediaId: String) = MadeWith(SoundSettings(boost = VolumeBoost.AUTO))
        override fun renew(mediaId: String) = Unit
        override fun sameAgain(mediaId: String) = Unit
    }
    private var card: Sending? = null
    private val recorder = SendingRecorder(Receiver("Plain TV")) { card = it.last() }.apply { begin("talk") }
    private val heard = HeardAtOnce(held, ::there, { recorder }, ticker) { 0 }.apply { follow(player) }

    private fun there() = PlaysAndHolds(
        PlaysThere("talk", player.playWhenReady, isPlaying = false, leftMs = 600_000),
        fetchAgain = null,
    ) { watch.sendOnceMore("talk", it) }

    @Test
    fun `it is sent once from its place, and waits`() {
        heard.changed("the boost is on")

        player.play()

        assertEquals(listOf("sent from 42000", "play=true", "prepare"), told)
        assertEquals(Comes.ON_ITS_WAY, card?.newChoice?.comes)
    }

    @Test
    fun `told to play in the other way it is sent once too`() {
        player.playWhenReady = true

        assertEquals(listOf("sent from 42000", "play=true", "prepare"), told)
    }
}
