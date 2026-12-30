package com.dewijones92.totum.downloads

import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.BundledBinaries
import com.dewijones92.totum.common.OutsideProgram
import com.dewijones92.totum.playback.cast.VideoHeightProbe
import com.dewijones92.totum.playback.cast.castTools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TheBundledFfmpegRunsTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = File(context.cacheDir, "bundled-ffmpeg").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @Test
    fun `a separate picture and sound merge into one file`() {
        val merged = File(dir, "merged.mp4")

        ffmpeg(
            "-i",
            asset("gaps.mp4").path,
            "-i",
            asset("gaps.m4a").path,
            "-map",
            "0:v:0",
            "-map",
            "1:a:0",
            "-c",
            "copy",
            "-movflags",
            "+faststart",
            merged.path,
        )

        val kinds = tracksOf(merged)
        assertEquals("tracks $kinds", listOf("audio", "video"), kinds.map { it.substringBefore('/') }.sorted())
        assertLasts(SOUND_LASTS_S, merged)
    }

    @Test
    fun `a stretch is cut out of a sound the way a SponsorBlock segment is`() {
        val sound = asset("gaps.m4a")
        val parts = File(dir, "parts.ffconcat").apply {
            writeText(
                "ffconcat version 1.0\n" +
                    "file '${sound.path}'\noutpoint $CUT_FROM_S\n" +
                    "file '${sound.path}'\ninpoint $CUT_TO_S\n",
            )
        }
        val cut = File(dir, "cut.m4a")

        ffmpeg("-f", "concat", "-safe", "0", "-i", parts.path, "-map", "0", "-c", "copy", cut.path)

        assertEquals(1, tracksOf(cut).size)
        assertLasts(SOUND_LASTS_S - (CUT_TO_S - CUT_FROM_S), cut)
    }

    @Test
    fun `the height of a film is read with the bundled ffprobe`() {
        val film = asset("gaps.mp4")

        assertEquals(tallnessOf(film), VideoHeightProbe(context.castTools()).heightOf(film))
    }

    @Test
    fun `a program that never answers is ended on a phone too`() {
        val ended = OutsideProgram.run(listOf("/system/bin/sh", "-c", "echo begun; exec sleep 60"), limitMs = 1_000)

        assertTrue(ended.how, ended.timedOut)
        assertEquals("begun\n", ended.text)
    }

    private fun tallnessOf(film: File): Int {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(film.path)
            (0 until extractor.trackCount).map(extractor::getTrackFormat)
                .first { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/") }
                .let { minOf(it.getInteger(MediaFormat.KEY_WIDTH), it.getInteger(MediaFormat.KEY_HEIGHT)) }
        } finally {
            extractor.release()
        }
    }

    private fun assertLasts(expectedS: Double, file: File) {
        val told = run(
            BundledBinaries.FFPROBE,
            "-v",
            "error",
            "-show_entries",
            "format=duration",
            "-of",
            "default=noprint_wrappers=1:nokey=1",
            file.path,
        )
        val seconds = told.trim().toDoubleOrNull()
        assertTrue(
            "ffprobe said \"$told\" for ${file.name}, expected about $expectedS s",
            seconds != null && seconds in expectedS - TOLERANCE_S..expectedS + TOLERANCE_S,
        )
    }

    private fun ffmpeg(vararg arguments: String) {
        run(BundledBinaries.FFMPEG, "-y", "-nostdin", "-loglevel", "error", *arguments)
    }

    private fun run(binary: String, vararg arguments: String): String {
        val command = listOf(File(context.applicationInfo.nativeLibraryDir, binary).path) + arguments
        val ended = OutsideProgram.run(command, LIMIT_MS, errorsInOutput = true)
        Log.i("dewidebug", "bundled $binary ${arguments.toList()}: ${ended.how}: ${ended.text}")
        assertTrue("$binary: ${ended.how}: ${ended.text}", ended.succeeded)
        return ended.text
    }

    private fun tracksOf(file: File): List<String> {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.path)
            (0 until extractor.trackCount).map {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME).orEmpty()
            }
        } finally {
            extractor.release()
        }
    }

    private fun asset(name: String): File = File(dir, name).also { file ->
        instrumentation.context.assets.open(name).use { input -> file.outputStream().use(input::copyTo) }
    }

    private companion object {
        const val SOUND_LASTS_S = 24.0
        const val CUT_FROM_S = 6.0
        const val CUT_TO_S = 14.0
        const val TOLERANCE_S = 0.5
        const val LIMIT_MS = 30_000L
    }
}
