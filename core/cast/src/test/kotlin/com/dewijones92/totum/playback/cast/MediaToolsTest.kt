package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MediaToolsTest {

    private val dir = Files.createTempDirectory("media-tools").toFile()
    private val runs = File(dir, "runs")

    private fun script(name: String, body: String): File = File(dir, name).apply {
        writeText("#!/bin/bash\n$body\n")
        setExecutable(true)
    }

    private fun tools(ffmpeg: File? = null, ffprobe: File? = null) =
        MediaTools(ffmpeg, ffprobe, File(dir, "cache"), File(dir, "keep"))

    private val source = File(dir, "film.mkv").apply { writeBytes(ByteArray(2_000)) }

    private val copying = "echo run >> \"${runs.path}\"; echo remuxed > \"\${@: -1}\""

    @Test
    fun `a video track is copied out by ffmpeg into a fragmented MP4, and asking again reuses it`() {
        val ffmpeg = script("ffmpeg", copying)
        val progress = mutableListOf<Int>()

        val first = VideoRemux.videoOnly(tools(ffmpeg), source, "film", 10_000_000) { progress += it }
        val again = VideoRemux.videoOnly(tools(ffmpeg), source, "film")

        assertEquals("mp4", first!!.extension)
        assertEquals("remuxed", first.readText().trim())
        assertEquals(first, again)
        assertEquals(1, runs.readLines().size)
    }

    @Test
    fun `when MP4 will not do, WebM is tried, and when neither does there is no file`() {
        val mp4Fails = script(
            "ffmpeg",
            "echo run >> \"${runs.path}\"; case \"\$*\" in *' mp4 '*) exit 1;; esac; echo w > \"\${@: -1}\"",
        )
        val webm = VideoRemux.videoOnly(tools(mp4Fails), source, "film")

        assertEquals("webm", webm!!.extension)
        assertEquals(2, runs.readLines().size)

        val other = File(dir, "other.mkv").apply { writeBytes(ByteArray(10)) }
        val neither = script("ffmpeg2", "exit 1")
        assertNull(VideoRemux.videoOnly(tools(neither), other, "other"))
    }

    @Test
    fun `with no ffmpeg a download cannot be remuxed`() {
        assertNull(VideoRemux.videoOnly(tools(null), source, "film"))
        assertNull(VideoRemux.videoOnly(tools(File(dir, "missing")), source, "film"))
    }

    private val listing = "echo '0,subrip,eng'; echo '1,ass,fre'; echo '2,subrip,'"

    private val multiOutputFfmpeg = """
        echo run >> "${runs.path}"
        args=("${'$'}@")
        i=0
        while [ "${'$'}i" -lt "${'$'}{#args[@]}" ]; do
          if [ "${'$'}{args[${'$'}i]}" = "-map" ]; then
            idx="${'$'}{args[${'$'}((i+1))]#0:}"
          elif [ "${'$'}{args[${'$'}i]}" = "-f" ]; then
            fmt="${'$'}{args[${'$'}((i+1))]}"
            out="${'$'}{args[${'$'}((i+2))]}"
            if [ "${'$'}fmt" = "webvtt" ]; then
              printf 'WEBVTT\n\n00:00:01.500 --> 00:00:02.000\nTrack %s\n' "${'$'}idx" > "${'$'}out"
            else
              printf '1\n00:00:01,500 --> 00:00:02,000\nTrack %s\n' "${'$'}idx" > "${'$'}out"
            fi
          fi
          i=${'$'}((i+1))
        done
    """.trimIndent()

    @Test
    fun `a film's text subtitles are saved as WebVTT in one pass, the others named and left`() {
        val tools = tools(script("ffmpeg", multiOutputFfmpeg), script("ffprobe", listing))

        assertFalse(EmbeddedSubtitles.isDone(tools, source))
        val saved = EmbeddedSubtitles.prepare(tools, source)

        assertEquals(2, saved)
        assertTrue(EmbeddedSubtitles.isDone(tools, source))
        val kept = EmbeddedSubtitles.kept(tools, source)
        assertEquals(listOf("eng", "und"), kept.map { it.language })
        assertTrue(kept.first().file.readText().startsWith("WEBVTT"))
        assertTrue(kept.first().file.readText().contains("00:00:01.500"))
        assertEquals(2, EmbeddedSubtitles.prepare(tools, source))
        assertEquals(1, runs.readLines().size)
    }

    @Test
    fun `many embedded SRT and WebVTT tracks are extracted in one pass in numeric stream order`() {
        val many = listOf(
            "2,subrip,eng",
            "3,ass,fre",
            "4,webvtt,spa",
            "5,hdmv_pgs_subtitle,eng",
            "6,subrip,deu",
            "7,subrip,ita",
            "8,subrip,por",
            "9,subrip,jpn",
            "10,subrip,eng",
            "11,webvtt,kor",
        ).joinToString("; ") { "echo '$it'" }
        val tools = tools(script("ffmpeg", multiOutputFfmpeg), script("ffprobe", many))

        val saved = EmbeddedSubtitles.prepare(tools, source)

        assertEquals(8, saved)
        assertEquals(1, runs.readLines().size)
        val kept = EmbeddedSubtitles.kept(tools, source)
        assertEquals(listOf("eng", "spa", "deu", "ita", "por", "jpn", "eng", "kor"), kept.map { it.language })
        assertEquals(
            listOf(
                "2-eng.vtt",
                "4-spa.vtt",
                "6-deu.vtt",
                "7-ita.vtt",
                "8-por.vtt",
                "9-jpn.vtt",
                "10-eng.vtt",
                "11-kor.vtt"
            ),
            kept.map { it.file.name },
        )
        kept.forEach { track ->
            val text = track.file.readText()
            assertTrue(track.file.name, text.startsWith("WEBVTT"))
            assertTrue(track.file.name, "00:00:01.500" in text)
        }
    }

    @Test
    fun `when single-pass extraction fails on one corrupt track, per-track fallback saves the rest`() {
        val three = "echo '2,subrip,eng'; echo '3,subrip,fre'; echo '4,subrip,spa'"
        val failOnThree = """
            echo run >> "${runs.path}"
            case "${'$'}*" in *"-map 0:3"*) exit 1;; esac
            args=("${'$'}@")
            i=0
            while [ "${'$'}i" -lt "${'$'}{#args[@]}" ]; do
              if [ "${'$'}{args[${'$'}i]}" = "-f" ]; then
                out="${'$'}{args[${'$'}((i+2))]}"
                printf '1\n00:00:01,500 --> 00:00:02,000\nOk\n' > "${'$'}out"
              fi
              i=${'$'}((i+1))
            done
        """.trimIndent()
        val tools = tools(script("ffmpeg", failOnThree), script("ffprobe", three))

        val saved = EmbeddedSubtitles.prepare(tools, source)

        assertEquals(2, saved)
        assertTrue(EmbeddedSubtitles.isDone(tools, source))
        assertEquals(listOf("eng", "spa"), EmbeddedSubtitles.kept(tools, source).map { it.language })
        assertEquals(4, runs.readLines().size)
    }

    @Test
    fun `when every extractable track fails, the file is not marked done`() {
        val tools = tools(script("ffmpeg", "echo run >> \"${runs.path}\"; exit 1"), script("ffprobe", listing))

        assertEquals(0, EmbeddedSubtitles.prepare(tools, source))
        assertFalse(EmbeddedSubtitles.isDone(tools, source))
        assertEquals(emptyList<String>(), EmbeddedSubtitles.kept(tools, source).map { it.language })
    }

    @Test
    fun `with no ffmpeg or ffprobe nothing is saved and it is not marked done`() {
        assertEquals(0, EmbeddedSubtitles.prepare(tools(), source))
        assertFalse(EmbeddedSubtitles.isDone(tools(), source))
        assertEquals(emptyList<String>(), EmbeddedSubtitles.kept(tools(), source).map { it.language })
    }

    @Test
    fun `a failing ffprobe saves nothing and does not mark the file done`() {
        val tools = tools(script("ffmpeg", multiOutputFfmpeg), script("ffprobe", "exit 3"))

        assertEquals(0, EmbeddedSubtitles.prepare(tools, source))
        assertFalse(EmbeddedSubtitles.isDone(tools, source))
        assertEquals(emptyList<String>(), EmbeddedSubtitles.kept(tools, source).map { it.language })
    }
}
