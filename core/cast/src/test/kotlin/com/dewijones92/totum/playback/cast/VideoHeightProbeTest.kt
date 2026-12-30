package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class VideoHeightProbeTest {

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
    fun withoutFfprobeThereIsNoHeightAndNoCrash() {
        val tools = MediaTools(null, File("/nonexistent/ffprobe"), File("/tmp"), File("/tmp"))
        assertNull(VideoHeightProbe(tools).heightOf(File("/tmp/none.media")))
    }
}
