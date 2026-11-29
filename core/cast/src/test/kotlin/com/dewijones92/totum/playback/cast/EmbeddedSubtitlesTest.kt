package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EmbeddedSubtitlesTest {

    @Test
    fun `an SRT track becomes WebVTT the TV can show`() {
        val srt = "1\r\n00:00:01,000 --> 00:00:03,500\r\nWake up, Neo.\r\n\r\n2\r\n00:01:02,250 --> 00:01:04,000\r\n" +
            "<i>Follow the</i>\r\nwhite rabbit.\r\n"

        assertEquals(
            "WEBVTT\n\n1\n00:00:01.000 --> 00:00:03.500\nWake up, Neo.\n\n2\n00:01:02.250 --> 00:01:04.000\n" +
                "<i>Follow the</i>\nwhite rabbit.\n",
            EmbeddedSubtitles.srtToVtt(srt),
        )
    }

    @Test
    fun `ffprobe's listing names each text track, its codec and language`() {
        val listing = "2,subrip,eng\n3,ass,fre\n4,hdmv_pgs_subtitle,eng\n5,subrip\n"

        assertEquals(
            listOf(
                EmbeddedSubtitles.Stream(2, "subrip", "eng"),
                EmbeddedSubtitles.Stream(3, "ass", "fre"),
                EmbeddedSubtitles.Stream(4, "hdmv_pgs_subtitle", "eng"),
                EmbeddedSubtitles.Stream(5, "subrip", "und"),
            ),
            EmbeddedSubtitles.streamsOf(listing),
        )
    }

    @Test
    fun `real ffmpeg extracts multiple SRT and WebVTT tracks from an MKV in one pass`() {
        val ffmpeg = which("ffmpeg")
        val ffprobe = which("ffprobe")
        assumeTrue(ffmpeg != null && ffprobe != null)
        val dir = Files.createTempDirectory("embedded-subs-real").toFile()
        try {
            val srtEng = File(dir, "eng.srt").apply { writeText("1\n00:00:01,000 --> 00:00:02,000\nHello TV\n") }
            val srtFre = File(dir, "fre.srt").apply { writeText("1\n00:00:01,000 --> 00:00:02,000\nBonjour TV\n") }
            val vttSpa = File(dir, "spa.vtt").apply { writeText("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nHola TV\n") }
            val mkv = File(dir, "film.mkv")
            val built = ProcessBuilder(
                ffmpeg!!.absolutePath, "-nostdin", "-loglevel", "error", "-y",
                "-f", "lavfi", "-i", "color=c=black:s=64x64:d=3",
                "-i", srtEng.absolutePath, "-i", srtFre.absolutePath, "-i", vttSpa.absolutePath,
                "-map", "0:v", "-map", "1:0", "-map", "2:0", "-map", "3:0",
                "-c:v", "libx264", "-c:s", "copy",
                "-metadata:s:s:0", "language=eng",
                "-metadata:s:s:1", "language=fre",
                "-metadata:s:s:2", "language=spa",
                mkv.absolutePath,
            ).start().waitFor()
            assumeTrue("ffmpeg could not build fixture", built == 0)

            val runs = File(dir, "runs")
            val countedFfmpeg = File(dir, "counted-ffmpeg").apply {
                writeText(
                    "#!/bin/bash\necho run >> \"${runs.absolutePath}\"\nexec \"${ffmpeg.absolutePath}\" \"\$@\"\n"
                )
                setExecutable(true)
            }
            val tools = MediaTools(countedFfmpeg, ffprobe, File(dir, "cache"), File(dir, "keep"))

            val saved = EmbeddedSubtitles.prepare(tools, mkv)

            assertEquals(3, saved)
            assertEquals(1, runs.readLines().size)
            val kept = EmbeddedSubtitles.kept(tools, mkv)
            assertEquals(listOf("eng", "fre", "spa"), kept.map { it.language })
            assertTrue(kept[0].file.readText().let { it.startsWith("WEBVTT") && "Hello TV" in it })
            assertTrue(kept[1].file.readText().let { it.startsWith("WEBVTT") && "Bonjour TV" in it })
            assertTrue(kept[2].file.readText().let { it.startsWith("WEBVTT") && "Hola TV" in it })
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun which(name: String): File? = System.getenv("PATH").orEmpty()
        .split(File.pathSeparatorChar)
        .map { File(it, name) }
        .firstOrNull { it.isFile && it.canExecute() }
}
