package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RewindSeekTest {

    @Test
    fun `with a video track playing the rewind lands on the keyframe at or before its target`() {
        val seek = rewindSeekFor(videoSelected = true, videoSwitchedOff = false)

        assertEquals(RewindLanding.KEYFRAME_AT_OR_BEFORE, seek.landing)
        assertTrue(seek.why, seek.why.contains("keyframe"))
    }

    @Test
    fun `with the video track switched off the rewind lands exactly, so the subtitle part cannot send it to 0`() {
        val seek = rewindSeekFor(videoSelected = false, videoSwitchedOff = true)

        assertEquals(RewindLanding.EXACTLY, seek.landing)
        assertTrue(seek.why, seek.why.contains("switched off"))
    }

    @Test
    fun `switched off wins over a track list that still says video, which lags the switch`() {
        assertEquals(RewindLanding.EXACTLY, rewindSeekFor(videoSelected = true, videoSwitchedOff = true).landing)
    }

    @Test
    fun `with no video track at all (sound only) the rewind lands exactly`() {
        val seek = rewindSeekFor(videoSelected = false, videoSwitchedOff = false)

        assertEquals(RewindLanding.EXACTLY, seek.landing)
        assertTrue(seek.why, seek.why.contains("no video track"))
    }
}
