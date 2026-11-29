package com.dewijones92.totum.ytdlp

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FfmpegMergeTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun standIn(name: String, body: String): String {
        assumeTrue("needs a POSIX shell", File("/bin/sh").canExecute())
        val script = folder.newFile(name)
        script.writeText("#!/bin/sh\n$body\n")
        assertTrue(script.setExecutable(true))
        return script.absolutePath
    }

    private fun inputs() = folder.newFile("v.mp4") to folder.newFile("a.m4a")

    @Test
    fun `a merge that writes the output is a success, and the ffmpeg log is tidied away`() = runTest {
        val ffmpeg = standIn("ffmpeg-ok", """for last; do :; done; echo merged > "${'$'}last"""")
        val (video, audio) = inputs()
        val output = File(folder.root, "out.mkv")

        assertNull(FfmpegMerge.merge(ffmpeg, video, audio, output))

        assertTrue(output.exists())
        assertFalse("the ffmpeg log must not be left behind", File(folder.root, "out.mkv.ffmpeg.log").exists())
    }

    @Test
    fun `a non-zero exit is reported with the exit code and what ffmpeg said`() = runTest {
        val ffmpeg = standIn("ffmpeg-bad", "echo 'no such stream' >&2; exit 3")
        val (video, audio) = inputs()

        val failure = FfmpegMerge.merge(ffmpeg, video, audio, File(folder.root, "out.mkv"))

        assertEquals("ffmpeg exited 3: no such stream\n", failure)
    }

    @Test
    fun `ffmpeg saying more than the cap is cut, so a report is not flooded`() = runTest {
        val ffmpeg = standIn("ffmpeg-loud", "head -c 2000 /dev/zero | tr '\\0' 'x'; exit 1")
        val (video, audio) = inputs()

        val failure = checkNotNull(FfmpegMerge.merge(ffmpeg, video, audio, File(folder.root, "out.mkv")))

        assertEquals("ffmpeg exited 1: ".length + 400, failure.length)
    }

    @Test
    fun `an exit of zero with nothing written is still a failure`() = runTest {
        val ffmpeg = standIn("ffmpeg-silent", "exit 0")
        val (video, audio) = inputs()

        assertEquals("ffmpeg wrote nothing", FfmpegMerge.merge(ffmpeg, video, audio, File(folder.root, "out.mkv")))
    }

    @Test
    fun `an exit of zero with an empty output is still a failure`() = runTest {
        val ffmpeg = standIn("ffmpeg-empty", """for last; do :; done; : > "${'$'}last"""")
        val (video, audio) = inputs()

        assertEquals("ffmpeg wrote nothing", FfmpegMerge.merge(ffmpeg, video, audio, File(folder.root, "out.mkv")))
    }
}
