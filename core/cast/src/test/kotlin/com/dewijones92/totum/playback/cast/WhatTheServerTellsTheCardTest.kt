package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Unseen
import com.dewijones92.totum.domain.sending.Why
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.nio.file.Files

class WhatTheServerTellsTheCardTest {

    private val port = ServerSocket(0).use { it.localPort }
    private val host = FakeCastHost("http://pi:$port")
    private val tv = FakeCastTv(CastScreen("Plain TV", setOf(VideoCodecFamily.AVC), 1080, known = true))
    private val dir = Files.createTempDirectory("cast-card").toFile()
    private var skips = false
    private var boosted = false
    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { skips },
        host = host,
        tvs = tv,
        tools = null,
        port = port,
        probeRung = { rung ->
            StreamLayout(
                Container.MP4,
                rung.codec!!,
                ByteSpan(0, 219),
                ByteSpan(220, 4_000),
                width = rung.height * 16 / 9,
                height = rung.height,
            )
        },
        boosts = { boosted },
    )

    @After
    fun tidy() {
        server.stopAll()
        dir.deleteRecursively()
    }

    private fun film(name: String): CastItem {
        val file = File(dir, name)
        file.writeBytes(checkNotNull(javaClass.getResourceAsStream("/cast/$name")).use { it.readBytes() })
        return CastItem("film", file.path, durationMs = 4_000)
    }

    private val song = CastItem("song", "https://example.com/talk.mp3", listening = true)

    private fun get(url: String) = fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port"))

    private fun startedOf(item: CastItem): String = server.urlFor(item)!!.also { get(it) }.substringBeforeLast('/')

    private val told: Sending get() = tv.told.single()

    private fun why() = ((told.sound as Part.Sent).made as Made.Converted).why.reason

    private fun state(kind: StepKind) = told.steps.first { it.kind == kind }.state

    @Test
    fun `a film goes out in a new wrapping, and each step is ticked when it is seen`() {
        val base = startedOf(film("avc.mkv"))

        assertEquals("AVC", (told.picture as Part.Sent).what.codec)
        assertEquals(Made.Repackaged("MKV", "MP4"), (told.picture as Part.Sent).made)
        assertEquals(ComesFrom.PI, told.from)
        assertTrue(state(StepKind.MADE_READY) is StepState.Done)
        assertTrue(state(StepKind.ASKED_TO_PLAY) is StepState.Done)
        assertTrue(state(StepKind.FETCHES_PICTURE) is StepState.Going)

        get("$base/video/0.m4s")
        assertTrue(state(StepKind.FETCHES_PICTURE) is StepState.Done)
        assertTrue(state(StepKind.FETCHES_SOUND) is StepState.Going)

        get("$base/audio/init.mp4")
        assertTrue(state(StepKind.FETCHES_SOUND) is StepState.Going)
        get("$base/audio/0.m4s")
        assertTrue(state(StepKind.FETCHES_SOUND) is StepState.Done)
    }

    @Test
    fun `a file that is cut as it lies there is sent as it is`() {
        startedOf(film("avc-fragmented-sidx.mp4"))

        assertEquals(Part.Sent(Shape("AVC", "MP4", 180), Made.AsItIs), told.picture)
    }

    @Test
    fun `a picture the TV cannot show is left out, with what it is and why`() {
        startedOf(film("hevc-audio-first.mkv"))

        val picture = told.picture as Part.LeftOut
        assertEquals(Why(Reason.CANNOT_PLAY_THIS_FORMAT), picture.why)
        assertEquals("HEVC", picture.what?.codec)
        assertEquals(StepState.NotNeeded, state(StepKind.FETCHES_PICTURE))
        assertTrue(told.sound is Part.Sent)
    }

    @Test
    fun `a picture too big for the TV is said to be too big, not of a kind it cannot play`() {
        tv.screen = CastScreen("Tiny TV", setOf(VideoCodecFamily.AVC), 100, known = true)

        startedOf(film("avc.mkv"))

        assertEquals(Why(Reason.CANNOT_PLAY_THIS_SIZE), (told.picture as Part.LeftOut).why)
    }

    @Test
    fun `a container that cannot be sent is named, and a sound file has no picture to miss`() {
        startedOf(film("picture.avi"))
        assertEquals(Part.LeftOut(Why(Reason.THIS_WAY_CANNOT_CARRY_IT), Shape(container = "AVI")), told.picture)

        server.release("film")
        startedOf(film("song.mp3"))
        assertEquals(Part.NotThere, told.picture)
    }

    @Test
    fun `the sound is always made anew, and the reason is the silences only while they are cut`() {
        startedOf(song)
        assertEquals(Shape("AAC", "MP4", channels = 2), (told.sound as Part.Sent).what)
        assertEquals(Reason.NEARLY_EVERY_DEVICE_PLAYS_IT, why())
        assertEquals(Part.LeftOut(Why(Reason.ONLY_SOUND_WAS_ASKED_FOR)), told.picture)

        server.release("song")
        skips = true
        startedOf(song)
        assertEquals(Reason.SILENCE_SKIPPING_IS_ON, why())
    }

    @Test
    fun `a volume boost is the reason before the silences, and the next piece says so when it is switched off`() {
        skips = true
        boosted = true
        val base = startedOf(song)
        assertEquals(Reason.BOOST_IS_ON, why())

        boosted = false
        get("$base/audio/0.m4s")

        assertEquals(Reason.SILENCE_SKIPPING_IS_ON, why())
    }

    @Test
    fun `what the TV fetches from somewhere else is not ticked, for nobody here sees it`() {
        server.urlFor(CastItem("live", "https://example.com/stream.m3u8"))

        assertEquals(ComesFrom.INTERNET, told.from)
        assertEquals(StepState.NotNeeded, state(StepKind.MADE_READY))
        assertEquals(StepState.CannotSee(Unseen.FETCHED_ELSEWHERE), state(StepKind.FETCHES_SOUND))
        assertEquals(Made.AsItIs, (told.picture as Part.Sent).made)
    }

    @Test
    fun `with no address to give the TV the item fails at once, and says so`() {
        host.base = null

        server.urlFor(song)

        assertEquals(Why(Reason.NO_ADDRESS), (state(StepKind.MADE_READY) as StepState.Failed).why)
    }

    @Test
    fun `after a step down the first way stands under what was tried, and the item goes out again`() {
        val ladder = listOf(1080, 720).map { CastRung("https://rr.googlevideo.com/$it", it, "avc1.64001f", fps = 30) }
        val item = CastItem(
            "yt",
            "https://rr.googlevideo.com/videoplayback?id=1",
            separateAudioUrl = "https://rr.googlevideo.com/audio",
            ladder = ladder,
            durationMs = 6_000,
        )
        startedOf(item)
        assertEquals(1080, (told.picture as Part.Sent).what.height)

        server.stepDown("yt")
        startedOf(item)

        assertEquals(720, (told.picture as Part.Sent).what.height)
        val before = told.tried.single()
        assertEquals(Reason.TOO_SLOW, before.why.reason)
        assertEquals(1080, (before.picture as Part.Sent).what.height)
    }

    @Test
    fun `an item let go only to be sent smaller keeps what was tried, and the next steps are told`() {
        val rungs = listOf(1080, 720).map { CastRung("https://rr.googlevideo.com/$it", it, "avc1.64001f", fps = 30) }
        val item = CastItem("yt", rungs[0].url, "https://rr.googlevideo.com/audio", ladder = rungs, durationMs = 6_000)
        startedOf(item)

        server.stepDown("yt")
        server.release("yt")
        startedOf(item)

        assertEquals(Reason.TOO_SLOW, told.tried.single().why.reason)
        assertEquals(720, (told.picture as Part.Sent).what.height)
        assertTrue(state(StepKind.MADE_READY) is StepState.Done)
        server.release("yt")
        assertEquals("a later end is an end", null, told.itemId)
    }

    @Test
    fun `an item that is let go is told about no more`() {
        startedOf(song)

        server.release("song")

        assertEquals(null, told.itemId)
    }
}
