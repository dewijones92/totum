package com.dewijones92.totum.playback

import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

@UnstableApi
@RunWith(AndroidJUnit4::class)
class ASoundWithNoDecoderIsToldTest {

    private val told = CopyOnWriteArrayList<PlaybackEvent.CouldNotPlay>()

    private fun played(name: String) =
        PlayedAsset.toTheEnd(name) { player -> listOf(SoundDecoderWatch({ player }) { told += it }) }

    @Test
    fun aFilmWhoseOnlySoundHasNoDecoderPlaysItsPictureAndSaysSoOnce() {
        val played = played("wma-sound.mkv")

        assertEquals(null, played.error)
        assertTrue(played.toString(), played.framesShown > 0)
        assertEquals(null, played.sound.format)
        assertEquals(PlaybackProblem.NoDecoderForSound("an unknown format", instead = null), told.single().problem)
    }

    @Test
    fun aFilmWithASecondSoundTrackThatDecodesPlaysThatOneAndSaysSo() {
        val played = played("wma-then-aac-sound.mkv")

        assertEquals(null, played.error)
        assertEquals("audio/mp4a-latm", played.sound.format)
        assertEquals(PlaybackProblem.NoDecoderForSound("an unknown format", instead = "AAC"), told.single().problem)
    }
}
