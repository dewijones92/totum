package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Unseen
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without
import com.dewijones92.totum.domain.sending.failure
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WhatTheServerTellsTheCardTest {

    private val port = TestPorts.free()
    private val host = FakeCastHost("http://pi:$port")
    private val tv = FakeCastTv(CastScreen("Plain TV", setOf(VideoCodecFamily.AVC), 1080, known = true))
    private val dir = Files.createTempDirectory("cast-card").toFile()
    private var skips = false
    private var boosted = false
    private val laterOn = mutableListOf<() -> Unit>()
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
        later = { _, work -> synchronized(laterOn) { laterOn += work } },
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

    private val song = CastItem("song", "https://example.com/talk.mp3", listening = true, picture = Picture.NO)

    private fun get(url: String, method: String = "GET") =
        fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port"), method = method)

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

        server.release("song")
        skips = true
        startedOf(song)
        assertEquals(Reason.SILENCE_SKIPPING_IS_ON, why())
    }

    @Test
    fun `a picture is said to be left out only where the item has one`() {
        val asked = Part.LeftOut(Why(Reason.ONLY_SOUND_WAS_ASKED_FOR))
        val pictures = mapOf(Picture.YES to asked, Picture.NO to Part.NotThere, Picture.UNKNOWN to Part.NotThere)

        pictures.forEach { (has, expected) ->
            startedOf(song.copy(picture = has))
            assertEquals("made for the TV, picture $has", expected, told.picture)
            server.release("song")

            originalOf(soundFile().copy(picture = has))
            assertEquals("the file as it is, picture $has", expected, told.picture)
            server.release("song")
        }
    }

    @Test
    fun `an original whose file was deleted is said to be gone at the first miss, and is not sent another way`() {
        val item = soundFile()
        val load = loaded(item)
        assertTrue(File(item.uri).delete())

        assertEquals(502, get(load.url).first)
        assertEquals("a question about it reads nothing", 200, get(load.url, "HEAD").first)

        assertEquals(listOf("song"), tv.filesGone)
        assertEquals(Why(Reason.FILE_IS_GONE), (state(StepKind.FETCHES_SOUND) as StepState.Failed).why)
        val over = load.ifRefused?.invoke(0) as NextWay.Over
        assertEquals("no other way brings it back", Reason.FILE_IS_GONE, over.why.reason)
        assertTrue("and none was tried", told.tried.isEmpty())
        assertEquals("and the card keeps the reason", Reason.FILE_IS_GONE, told.failure?.reason)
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

    private fun originalOf(item: CastItem): Original.Given =
        server.originalFor(item, "TV", TakesFiles { TakesFile.As(it.type) }) as Original.Given

    private fun soundFile(): CastItem = film("song.mp3").copy(mediaId = "song", listening = true)

    private fun withoutTheOriginal(vararg extras: Extra) =
        extras.map { Without(it, Why(Reason.THE_ORIGINAL_IS_SENT)) }

    @Test
    fun `an original is told as what it is, and is ticked and counted once the TV fetches it`() {
        val item = film("hvc1-whole-320x180.mp4")
        val given = originalOf(item)

        assertEquals(Part.Sent(Shape("HEVC", "MP4"), Made.AsItIs), told.picture)
        assertEquals(Made.AsItIs, (told.sound as Part.Sent).made)
        assertEquals(ComesFrom.PI, told.from)
        assertEquals(StepState.NotNeeded, state(StepKind.MADE_READY))
        assertEquals(StepState.Waiting, state(StepKind.FETCHES_PICTURE))

        get(given.url)
        assertTrue(state(StepKind.ASKED_TO_PLAY) is StepState.Done)
        assertTrue(state(StepKind.FETCHES_PICTURE) is StepState.Done)
        assertTrue(state(StepKind.FETCHES_SOUND) is StepState.Done)

        synchronized(laterOn) { laterOn.toList() }.forEach { it() }
        assertEquals(File(item.uri).length(), told.fetched?.bytes)
    }

    @Test
    fun `a sound file sent as it is has no picture to wait for`() {
        val given = originalOf(soundFile())
        get(given.url)

        assertEquals(Part.Sent(Shape(container = "MP3"), Made.AsItIs), told.sound)
        assertEquals(StepState.NotNeeded, state(StepKind.FETCHES_PICTURE))
        assertTrue(state(StepKind.FETCHES_SOUND) is StepState.Done)
    }

    @Test
    fun `what does not reach the TV with an original is said, and only what is switched on`() {
        originalOf(soundFile())
        assertEquals(emptyList<Without>(), told.without)

        boosted = true
        skips = true
        val given = originalOf(soundFile())
        assertEquals(withoutTheOriginal(Extra.BOOST, Extra.SILENCE_SKIPPING), told.without)

        boosted = false
        get(given.url)
        assertEquals("switched off while it plays", withoutTheOriginal(Extra.SILENCE_SKIPPING), told.without)

        originalOf(soundFile().copy(skipsSilence = false))
        assertEquals("this item keeps its silences", emptyList<Without>(), told.without)

        server.release("song")
        boosted = true
        originalOf(film("avc-bframes-moov-end.mp4"))
        assertEquals("the silences of a film are never cut", withoutTheOriginal(Extra.BOOST), told.without)
    }

    @Test
    fun `the boost switched while the original plays is told at once, though the TV asks for nothing new`() {
        originalOf(film("avc-bframes-moov-end.mp4"))

        boosted = true
        server.boostSwitched("film")
        assertEquals(withoutTheOriginal(Extra.BOOST), told.without)

        server.boostSwitched("film")
        assertEquals("said once", withoutTheOriginal(Extra.BOOST), told.without)

        boosted = false
        server.boostSwitched("film")
        assertEquals(emptyList<Without>(), told.without)
    }

    @Test
    fun `the boost switched while one plays is told of the next one too, which the TV was given already`() {
        originalOf(film("avc-bframes-moov-end.mp4"))
        val next = CastItem("next", "https://r1.googlevideo.com/videoplayback/a.m3u8")
        checkNotNull(server.urlFor(next, CastFormat.HLS))
        val without = { tv.told.associate { it.itemId to it.without } }

        boosted = true
        server.boostSwitched("film")
        val left = withoutTheOriginal(Extra.BOOST)
        assertEquals(mapOf("film" to left, "next" to left), without())

        boosted = false
        server.boostSwitched("film")
        assertEquals(mapOf("film" to emptyList<Without>(), "next" to emptyList()), without())
    }

    @Test
    fun `the boost is told to be left out of a live stream, which is only passed on`() {
        boosted = true
        val live = CastItem("live", LocalManifests.publish("live", "<MPD/>").value)

        checkNotNull(server.urlFor(live, CastFormat.DASH))

        assertEquals("live", told.itemId)
        assertEquals(withoutTheOriginal(Extra.BOOST), told.without)
    }

    @Test
    fun `the boost switched while Totum makes the sound leaves nothing out`() {
        val item = soundFile()
        get(checkNotNull(server.urlFor(item, CastFormat.HLS)))

        boosted = true
        server.boostSwitched(item.mediaId)

        assertEquals(emptyList<Without>(), told.without)
    }

    private fun loaded(item: CastItem): CastLoad {
        val wanted = WantedThere(item, "TV", CastFormat.HLS, TakesFiles { TakesFile.As(it.type) })
        return checkNotNull(server.walk(wanted).load(item.mediaId, startAtMs = 0))
    }

    @Test
    fun `after a refused original the boost reaches the TV again, and what was tried is told`() {
        boosted = true
        val item = soundFile()
        val load = loaded(item)

        assertEquals("with the original", withoutTheOriginal(Extra.BOOST), told.without)
        assertTrue("nothing was tried before", told.tried.isEmpty())

        val instead = (load.ifRefused?.invoke(0) as NextWay.Go).what
        get(instead.url)

        assertEquals(emptyList<Without>(), told.without)
        assertEquals(Reason.BOOST_IS_ON, why())
        val before = told.tried.single()
        assertEquals(Reason.REFUSED, before.why.reason)
        assertEquals(Part.Sent(Shape(container = "MP3"), Made.AsItIs), before.sound)
        assertTrue(state(StepKind.MADE_READY) is StepState.Done)

        server.urlFor(item, CastFormat.HLS)
        assertEquals("sent anew, it is a new try", 0, told.tried.size)
    }

    @Test
    fun `what a refused original still had under way is not counted for the way after it`() {
        val load = loaded(film("avc-bframes-moov-end.mp4"))
        get(load.url)

        load.ifRefused?.invoke(0)
        synchronized(laterOn) { laterOn.toList() }.forEach { it() }

        assertNull(told.fetched)
    }

    @Test
    fun `an item that is let go is told about no more`() {
        startedOf(song)

        server.release("song")

        assertEquals(null, told.itemId)
    }
}
