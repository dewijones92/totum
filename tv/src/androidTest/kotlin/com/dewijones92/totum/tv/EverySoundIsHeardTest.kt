package com.dewijones92.totum.tv

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.CastHttpServer
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.Says
import com.dewijones92.totum.playback.cast.tv.TvLoad
import com.dewijones92.totum.playback.cast.tv.eventually
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class EverySoundIsHeardTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val hears = HearsTheTone()
    private val server = CastHttpServer({ FilmForTheTv.reply(it.path) }, InetAddress.getByName("127.0.0.1"))
    private val port = server.start(0)
    private val plays = WhatThisTvPlays(context)
    private val player = onMain {
        ExoTvPlayer(context, TvVolume(context), plays::now, arrayOf(TeeAudioProcessor(hears))) { then -> then(true) }
    }
    private var number = 0L

    @After
    fun close() {
        player.stop()
        onMain { player.exo?.release() }
        server.stop()
    }

    private fun load(film: FilmForTheTv) {
        player.stop()
        onMain { hears.startAgain() }
        val url = "http://127.0.0.1:$port/$film"
        player.load(TvLoad(++number, url, 0L, true, 1f, "$film", null, anyAddress = true, playWhatYouCan = true))
    }

    private fun isHeard(film: FilmForTheTv) {
        eventually("a second of its sound", HEARD_MS) {
            player.now().failure != null || hears.hertz() != null
        }
        val now = player.now()
        assertEquals("it plays", null, now.failure)
        assertTrue("its sound is there: ${now.cannot}", now.cannot.none { it.part == CannotPlay.Part.SOUND })
        assertEquals("$film", TONE_HZ, hears.hertz()!!, TONE_HZ / 50)
    }

    private fun state() = "$hears ${player.now()}"

    @Test
    fun everyKindOfSoundIsTheRightTone() = forEachTelling(FilmForTheTv.all(), ::state) { film ->
        load(film)
        isHeard(film)
    }

    @Test
    fun theTvSaysThatItPlaysEveryOneOfThem() {
        val said = plays.now()
        val kinds = FilmForTheTv.all().map { it.sound }.distinct() - "audio/raw"
        assertEquals("of ${said.sound}", emptyList<String>(), kinds.filterNot { said.sound(it, 2) is Says.Yes })
    }

    @Test
    fun aJumpGoesOnWithTheSameTone() {
        val film = FilmForTheTv.all().first { it.sound == "audio/true-hd" }
        load(film)
        isHeard(film)

        player.seekTo(JUMPS_TO_MS)
        eventually("it goes on from there") { player.now().let { it.playing && it.positionMs >= JUMPS_TO_MS } }

        isHeard(film)
    }

    private companion object {
        const val TONE_HZ = 440.0
        const val JUMPS_TO_MS = 3_500L
        const val HEARD_MS = 15_000L
    }
}
