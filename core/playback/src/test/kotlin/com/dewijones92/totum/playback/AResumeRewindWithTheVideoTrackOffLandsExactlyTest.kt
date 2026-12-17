package com.dewijones92.totum.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.SeekParameters
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(UnstableApi::class)
class AResumeRewindWithTheVideoTrackOffLandsExactlyTest {

    private val fake = SeekRecordingPlayer()

    @Test
    fun `paused with no screen, the video track off, the rewind to 629856ms is an exact seek`() {
        fake.videoSwitchedOff = true

        fake.player.rewindToKeyframeBefore(629_856)

        assertEquals(listOf(SeekRecordingPlayer.Seek(SeekParameters.EXACT, 629_856)), fake.seeks)
        assertEquals(SeekParameters.EXACT, fake.seekParameters)
    }

    @Test
    fun `a sound-only item rewinds with an exact seek`() {
        fake.player.rewindToKeyframeBefore(2_303_769)

        assertEquals(listOf(SeekRecordingPlayer.Seek(SeekParameters.EXACT, 2_303_769)), fake.seeks)
    }

    @Test
    fun `with the picture on screen it still lands on the keyframe before, and the player goes back to exact`() {
        fake.player.rewindToKeyframeBefore(4_325_320, videoSelected = true)

        assertEquals(listOf(SeekRecordingPlayer.Seek(SeekParameters.PREVIOUS_SYNC, 4_325_320)), fake.seeks)
        assertEquals(SeekParameters.EXACT, fake.seekParameters)
    }

    @Test
    fun `a video track selected but switched off still rewinds exactly`() {
        fake.videoSwitchedOff = true

        fake.player.rewindToKeyframeBefore(629_856, videoSelected = true)

        assertEquals(listOf(SeekRecordingPlayer.Seek(SeekParameters.EXACT, 629_856)), fake.seeks)
    }
}
