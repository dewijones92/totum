package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Captions
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.URL
import java.nio.file.Files

/** A TV that lists no tracks says nothing of the captions in a film, so what was sent has to say it. */
class CaptionsInsideAFilmTest {

    private val dir = Files.createTempDirectory("cast-inside").toFile()
    private val keep = File(dir, "keep")
    private val tv = FakeCastTv()
    private val host = FakeCastHost(null)
    private val goOn = File(dir, "go-on")
    private val waits = File(dir, "waits.sh").apply {
        writeText("#!/bin/sh\nwhile [ ! -e '${goOn.path}' ]; do sleep 0.05; done\n")
        setExecutable(true)
    }
    private var server = serverWith(ffmpeg = null)

    private fun serverWith(ffmpeg: File?) = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = host,
        tvs = tv,
        tools = MediaTools(ffmpeg, ffmpeg, File(dir, "cache"), keep),
        port = 0,
    ).also { host.base = "http://127.0.0.1:${it.start()}" }

    @After
    fun tidy() {
        goOn.writeText("")
        server.stopAll()
        dir.deleteRecursively()
    }

    private class Reads(override val readsSubtitlesBeside: Takes?) : TakesFiles {
        override fun takes(file: FileKind) = TakesFile.As(file.type)
    }

    private val bytes = checkNotNull(javaClass.getResourceAsStream("/cast/avc.mkv")).use { it.readBytes() }
    private val film = File(dir, "film.mkv").apply { writeBytes(bytes) }

    private fun item(on: String?) = CastItem("film", film.path, defaultSubtitleLanguage = on, durationMs = 4_000)

    private fun areSaved(vararg names: String) {
        val saved = File(File(keep, "embedded-subs"), "${film.name}-${film.length()}").apply { mkdirs() }
        names.forEach { File(saved, "$it.vtt").writeText("WEBVTT\n\n00:01.000 --> 00:02.500\n$it\n") }
        File(saved, "done").writeText("${names.size}")
    }

    private fun sent(on: String?, reads: Takes?): CastLoad =
        checkNotNull(server.walk(WantedThere(item(on), "TV", CastFormat.HLS, Reads(reads))).load("Film", 0))
            .also { get(it.url) }

    private fun get(url: String) = URL(url).openStream().use { it.readBytes() }

    private val told: Sending get() = tv.told.last()

    @Test
    fun `the ones in a film can be chosen, beside the original and in the pieces`() {
        areSaved("2-eng", "3-fre", "4-und")

        for (reads in listOf(Takes.YES, Takes.NOT_SAID, Takes.NO)) {
            sent(on = null, reads)
            assertEquals("$reads", listOf("en", "fr", "und"), told.captionOffer)
            assertNull("$reads", told.captions)

            sent(on = "fr", reads)
            assertEquals("$reads", "fre", told.captions?.language)
            assertEquals("$reads", emptyList<Without>(), told.without)
        }
    }

    @Test
    fun `the words of the chosen one are what the TV reads`() {
        areSaved("2-eng", "3-fre", "4-und")

        for ((on, words) in mapOf("fr" to "3-fre", "und" to "4-und")) {
            val beside = checkNotNull(sent(on, Takes.YES).subtitles)
            assertTrue(on, words in String(get(beside.url)))
        }
        assertEquals(Captions("und", beside = true, fetched = true), told.captions)
    }

    @Test
    fun `none is offered where the TV has no place for them, or lists them itself`() {
        areSaved("2-eng")

        sent(on = null, reads = null)
        assertEquals(emptyList<String>(), told.captionOffer)

        get(checkNotNull(server.urlFor(item(on = null), CastFormat.DASH)))
        assertEquals(emptyList<String>(), told.captionOffer)
    }

    @Test
    fun `while they are taken out of the film, that is said, and only to somebody who has them on`() {
        server.stopAll()
        server = serverWith(ffmpeg = waits)
        val later = listOf(Without(Extra.CAPTIONS, Why(Reason.CAPTIONS_ARE_BEING_SAVED)))

        for (reads in listOf(Takes.YES, Takes.NOT_SAID)) {
            sent(on = "en", reads)
            assertEquals("$reads", later, told.without)
            assertEquals(emptyList<String>(), told.captionOffer)

            sent(on = null, reads)
            assertEquals("$reads", emptyList<Without>(), told.without)
        }
        get(checkNotNull(server.urlFor(item(on = "en"), CastFormat.DASH)))
        assertEquals("on a Chromecast", later, told.without)
    }
}
