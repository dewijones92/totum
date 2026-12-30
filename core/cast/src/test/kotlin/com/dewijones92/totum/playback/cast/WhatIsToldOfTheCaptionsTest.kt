package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Captions
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URL
import java.nio.file.Files

/** The button and the card go by this, so it is what the device was given, and not what was chosen. */
class WhatIsToldOfTheCaptionsTest {

    private val dir = Files.createTempDirectory("cast-captions").toFile()
    private val tv = FakeCastTv()
    private val host = FakeCastHost(null)
    private var list = ""
    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = host,
        tvs = tv,
        tools = null,
        port = 0,
        upstream = { _, _ ->
            val body = list.toByteArray()
            UpstreamReply(200, Http.HLS_PLAYLIST, null, body.size.toLong()) { ByteArrayInputStream(body) }
        },
        later = { _, _ -> },
    )
    private val words = listOf("en", "cy").map { language ->
        val file = File(dir, "$language.vtt").apply { writeText("WEBVTT\n\n00:01.000 --> 00:02.500\n$language\n") }
        CastSubtitleSource(file.path, language, language)
    }

    init {
        server.start().also { host.base = "http://127.0.0.1:$it" }
    }

    @After
    fun tidy() {
        server.stopAll()
        dir.deleteRecursively()
    }

    private class Reads(override val readsSubtitlesBeside: Takes?) : TakesFiles {
        override fun takes(file: FileKind) = TakesFile.As(file.type)
    }

    private fun item(name: String, on: String? = "cy"): CastItem {
        val file = File(dir, name)
        file.writeBytes(checkNotNull(javaClass.getResourceAsStream("/cast/$name")).use { it.readBytes() })
        return CastItem("a", file.path, subtitles = words, defaultSubtitleLanguage = on, durationMs = 4_000)
    }

    private fun film(on: String? = "cy") = item("avc-bframes-moov-faststart.mp4", on)

    private fun sent(item: CastItem, reads: Takes?): CastLoad =
        checkNotNull(server.walk(WantedThere(item, "TV", CastFormat.HLS, Reads(reads))).load("Film", 0))

    private fun get(url: String) = URL(url).openStream().use { it.readBytes() }

    private val told: Sending get() = tv.told.last()

    private fun leftOut(why: Reason) = listOf(Without(Extra.CAPTIONS, Why(why)))

    @Test
    fun `beside a film they are told to be there, and fetched once the TV has asked for the words`() {
        for (reads in listOf(Takes.YES, Takes.NOT_SAID)) {
            val load = sent(film(), reads)
            assertEquals("$reads", Captions("cy", beside = true), told.captions)

            get(load.url)
            assertEquals("the film is not the words", Captions("cy", beside = true), told.captions)
            get(checkNotNull(load.subtitles).url)
            assertEquals(Captions("cy", beside = true, fetched = true), told.captions)
            assertEquals(emptyList<Without>(), told.without)
        }
    }

    @Test
    fun `in the pieces they are told to be there once those are made, and fetched with their text`() {
        val load = sent(film(), Takes.NO)
        assertNull(load.file)

        get(load.url)
        val base = load.url.substringBeforeLast('/')
        get("$base/subtitles/1.m3u8")
        assertEquals("a list is no text yet", Captions("cy"), told.captions)
        get("$base/subtitles/1.vtt")

        assertEquals(Captions("cy", fetched = true), told.captions)
        assertEquals(emptyList<Without>(), told.without)
    }

    @Test
    fun `an original that has no place for them says so, and goes on saying it while the TV fetches`() {
        val load = sent(film(), reads = null)

        assertNull(load.subtitles)
        assertEquals(leftOut(Reason.THIS_WAY_CANNOT_CARRY_IT), told.without)
        get(load.url)
        assertEquals(leftOut(Reason.THIS_WAY_CANNOT_CARRY_IT), told.without)
        assertNull(told.captions)
    }

    @Test
    fun `a TV that reads none and refused the pieces gets the film without them, unless it asks for them after all`() {
        val load = sent(film(), Takes.NO)
        val instead = (checkNotNull(load.ifRefused).invoke(0) as NextWay.Go).what
        assertNotNull("the original comes next", instead.file)
        assertEquals(leftOut(Reason.CANNOT_PLAY_THIS_FORMAT), told.without)

        get(checkNotNull(instead.subtitles).url)

        assertEquals(emptyList<Without>(), told.without)
        assertEquals(Captions("cy", beside = true, fetched = true), told.captions)
    }

    @Test
    fun `nothing is missing where they are off, where there is none, and with a sound, which stays as it is`() {
        val song = item("song.mp3")
        val noFrench = film(on = "fr")
        for (item in listOf(film(on = null), noFrench, song, film().copy(subtitles = emptyList()))) {
            for (reads in listOf(null, Takes.NO, Takes.YES)) {
                assertNotNull("$reads ${item.uri}", sent(item, reads).file)
                assertNull(told.captions)
                assertEquals(emptyList<Without>(), told.without)
            }
        }
    }

    private fun passedOn(
        text: String,
        durationMs: Long? = 15_000,
        format: CastFormat = CastFormat.HLS,
        listening: Boolean = false,
    ): String {
        list = text
        val item = CastItem("a", LIST, subtitles = words, defaultSubtitleLanguage = "cy", durationMs = durationMs)
            .copy(listening = listening)
        return checkNotNull(server.urlFor(item, format))
    }

    @Test
    fun `a stream that is passed on shows the chosen ones, and other ones are worth a new sending`() {
        val url = passedOn(VARIANTS)
        val lines = String(get(url)).lines().filter { "TYPE=SUBTITLES" in it }

        assertEquals(listOf(false, true), lines.map { "DEFAULT=YES,AUTOSELECT=YES" in it })
        assertEquals(Captions("cy"), told.captions)
        val given = checkNotNull(server.captionsOf("a"))
        assertEquals(listOf(1, 0, null), listOf(given.shown, given.shownFor("en"), given.shownFor(null)))

        get("${url.substringBeforeLast('/')}/subtitles/1.vtt")
        assertEquals(Captions("cy", fetched = true), told.captions)
    }

    @Test
    fun `a stream with no place for them says so once the TV has its list`() {
        for (text in listOf(ONE_PICTURE, "$VARIANTS\n#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"own\"")) {
            get(passedOn(text))

            assertEquals(leftOut(Reason.THE_ORIGINAL_IS_SENT), told.without)
            assertNull(told.captions)
            assertNull("a new sending would not bring them", server.captionsOf("a"))
        }
    }

    @Test
    fun `other captions send no live stream again, nor one to a device that is told while it plays`() {
        passedOn(VARIANTS, durationMs = null)
        assertNull(server.captionsOf("a"))
        assertFalse(told.hasAllCaptions)
        passedOn(VARIANTS, format = CastFormat.DASH)
        assertNull(server.captionsOf("a"))
        assertTrue("so none are missing there, whichever are chosen", told.hasAllCaptions)
        assertNull(told.captions)
    }

    @Test
    fun `a stream with no place for them gives none to a device that is told while it plays either`() {
        get(passedOn(ONE_PICTURE, format = CastFormat.DASH))

        assertFalse(told.hasAllCaptions)
        assertNull(told.captions)
    }

    @Test
    fun `whoever only listens to a stream that is passed on is sent nothing anew for other captions`() {
        passedOn(VARIANTS, listening = true)

        assertNull(server.captionsOf("a"))
    }

    @Test
    fun `words that could not be fetched do not count as read, and are tried again when they are asked for`() {
        val load = sent(film(), Takes.YES)
        val address = checkNotNull(load.subtitles).url
        val kept = words.map { File(it.location) }.associateWith { it.readText() }
        kept.keys.forEach { it.delete() }

        assertTrue(runCatching { get(address) }.isFailure)
        assertEquals(Captions("cy", beside = true), told.captions)

        kept.forEach { (file, text) -> file.writeText(text) }
        get(address)
        assertEquals(Captions("cy", beside = true, fetched = true), told.captions)
    }

    @Test
    fun `a device that is told while it plays has them all with a film that is cut up too, on or off`() {
        for (on in listOf("cy", null)) {
            val item = film(on).copy(uri = File(dir, "avc-bframes-moov-faststart.mp4").path)
            get(checkNotNull(server.urlFor(item, CastFormat.DASH)))

            assertTrue("$on", told.hasAllCaptions)
            assertNull(told.captions)
            assertEquals(emptyList<Without>(), told.without)
        }
    }

    private companion object {
        const val LIST = "https://manifest.googlevideo.com/api/manifest/hls_playlist/id/x/index.m3u8"
        const val VARIANTS = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=700000,RESOLUTION=640x360\n" +
            "https://rr1.googlevideo.com/hls/360.m3u8"
        const val ONE_PICTURE = "#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5.0,\nhttps://rr1.googlevideo.com/seg.ts\n" +
            "#EXT-X-ENDLIST\n"
    }
}
