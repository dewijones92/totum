package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

class VideoHeightProbeTest {

    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun theHeightIsReadFromTheFirstPairFfprobePrints() {
        assertEquals(720, videoHeightFrom("1280,720\n"))
        assertEquals(1080, videoHeightFrom("1920,1080,\n"))
        assertEquals(480, videoHeightFrom("\n 854,480 \n"))
        assertEquals("a wide film keeps its height", 804, videoHeightFrom("1920,804\n"))
    }

    @Test
    fun anUprightVideoIsNamedByItsShorterSide() {
        assertEquals(1080, videoHeightFrom("1080,1920\n"))
        assertEquals(720, videoHeightFrom("720,1280\n"))
        assertEquals(1080, videoHeightFrom("1080,1080\n"))
    }

    @Test
    fun noVideoStreamOrAnErrorLineGivesNoHeight() {
        assertNull(videoHeightFrom(""))
        assertNull(videoHeightFrom("N/A,N/A\n"))
        assertNull(videoHeightFrom("0,0\n"))
        assertNull(videoHeightFrom("1920,N/A\n"))
        assertNull(videoHeightFrom("1080\n"))
        assertNull(videoHeightFrom("moov atom not found\n"))
    }

    @Test
    fun aChildThatHoldsTheOutputOpenDoesNotHoldTheAnswerUp() {
        val ffprobe = File(folder.root, "ffprobe").apply {
            writeText("#!/bin/sh\nsleep 60 &\necho 1280,720\n")
            setExecutable(true)
        }
        val started = System.nanoTime()

        assertEquals(720, VideoHeightProbe(MediaTools(null, ffprobe, folder.root, folder.root)).heightOf(ffprobe))

        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 15)
    }

    @Test
    fun withoutFfprobeThereIsNoHeightAndNoCrash() {
        val tools = MediaTools(null, File("/nonexistent/ffprobe"), File("/tmp"), File("/tmp"))
        assertNull(VideoHeightProbe(tools).heightOf(File("/tmp/none.media")))
    }
}
