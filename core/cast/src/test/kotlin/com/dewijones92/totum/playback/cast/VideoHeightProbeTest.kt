package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class VideoHeightProbeTest {

    @Test
    fun theHeightIsTheFirstNumberFfprobePrints() {
        assertEquals(720, videoHeightFrom("720\n"))
        assertEquals(1080, videoHeightFrom("1080,\n"))
        assertEquals(480, videoHeightFrom("\n 480 \n"))
    }

    @Test
    fun noVideoStreamOrAnErrorLineGivesNoHeight() {
        assertNull(videoHeightFrom(""))
        assertNull(videoHeightFrom("N/A\n"))
        assertNull(videoHeightFrom("0\n"))
        assertNull(videoHeightFrom("moov atom not found\n"))
    }

    @Test
    fun withoutFfprobeThereIsNoHeightAndNoCrash() {
        val tools = MediaTools(null, File("/nonexistent/ffprobe"), File("/tmp"), File("/tmp"))
        assertNull(VideoHeightProbe(tools).heightOf(File("/tmp/none.media")))
    }
}
