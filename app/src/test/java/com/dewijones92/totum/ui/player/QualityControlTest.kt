package com.dewijones92.totum.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityControlTest {

    @Test
    fun `casting a video to a TV still offers Listen when the phone has no local video track`() {
        val castingVideo = QualityControl.None.copy(canListen = true, listening = false)

        assertTrue(castingVideo.offersListenOrWatch(hasVideo = false, hasPictureTrack = false))
    }

    @Test
    fun `listening to a video offers Watch on both phone and TV`() {
        val listeningVideo = QualityControl.None.copy(canListen = true, listening = true)

        assertTrue(listeningVideo.offersListenOrWatch(hasVideo = false, hasPictureTrack = false))
    }

    @Test
    fun `watching a video on the phone offers Listen`() {
        val watchingVideo = QualityControl.None.copy(canListen = true, listening = false)

        assertTrue(watchingVideo.offersListenOrWatch(hasVideo = true, hasPictureTrack = true))
    }

    @Test
    fun `plain audio never offers Listen or Watch`() {
        val plainAudio = QualityControl.None.copy(canListen = false, listening = false)
        val unknownAudioWhileListening = QualityControl.None.copy(canListen = false, listening = true)

        assertFalse(plainAudio.offersListenOrWatch(hasVideo = false, hasPictureTrack = false))
        assertFalse(unknownAudioWhileListening.offersListenOrWatch(hasVideo = false, hasPictureTrack = false))
    }

    @Test
    fun `a stream whose picture track is discovered while playing still offers Listen`() {
        val unknownPicture = QualityControl.None.copy(canListen = false, listening = false)

        assertTrue(unknownPicture.offersListenOrWatch(hasVideo = false, hasPictureTrack = true))
        assertTrue(unknownPicture.offersListenOrWatch(hasVideo = true, hasPictureTrack = false))
    }
}
