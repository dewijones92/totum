package com.dewijones92.totum.playback.cast

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.EXTRA_AUDIO_ONLY
import com.dewijones92.totum.playback.SilenceCuttingAudioProcessor
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@UnstableApi
@RunWith(AndroidJUnit4::class)
class WhatAKodiNearbyIsToldAboutTheStreamTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val files = mutableListOf<File>()

    private val homeServer = object : PublicCastApi {
        override fun start(request: CastOutStart) =
            CastOutAnswer(CastOutAnswer.PUBLIC, "https://$HOME/cast-out/ab/hls.m3u8", "a-session")

        override fun end(sessionIds: List<String>) = Unit
    }

    private val streams = CastStreams(
        context = instrumentation.targetContext,
        boost = { VolumeBoost.OFF },
        skipSilence = { false },
        newCutter = { SilenceCuttingAudioProcessor() },
        host = CastHost(instrumentation.targetContext),
        tvs = CastStatus { },
        publicRoute = PublicCastRoute({ true }, { HOME }, { true }, { false }, homeServer),
    )

    @After
    fun tidy() {
        streams.stopAll()
        files.forEach(File::delete)
    }

    private fun onThisPhone(asset: String): String {
        val file = File(instrumentation.targetContext.cacheDir, asset).also(files::add)
        instrumentation.context.assets.open(asset).use { from -> file.outputStream().use(from::copyTo) }
        return file.absolutePath
    }

    private fun hasPicture(
        uri: String,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_VIDEO,
        listening: Boolean = false,
        format: CastFormat = CastFormat.HLS_KODI_DLNA,
    ): Boolean? {
        val extras = android.os.Bundle().apply { putBoolean(EXTRA_AUDIO_ONLY, listening) }
        val item = MediaItem.Builder()
            .setMediaId("an-item")
            .setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setMediaType(mediaType).build())
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setExtras(extras).build())
            .build()
        return checkNotNull(streams.urlForNearby(item, "Kodi", format)) { "no address for a TV" }.picture
    }

    @Test
    fun whatThePhoneServesIsToldByWhatIsInTheFile() {
        val film = onThisPhone("keyframes-every-5s.mp4")
        val song = onThisPhone("keyframes-every-5s-sound-only.m4a")

        assertEquals(true, hasPicture(film))
        assertEquals(false, hasPicture(film, listening = true))
        assertEquals(false, hasPicture(song))
        assertNull(hasPicture(film, format = CastFormat.HLS))
    }

    @Test
    fun whatTheHomeServerServesIsToldByWhatTheAppMeantItToBe() {
        val film = "https://$HOME/torrents/film.mkv"

        assertEquals(true, hasPicture(film))
        assertEquals(false, hasPicture(film, listening = true))
        assertEquals(false, hasPicture(film, mediaType = MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE))
    }

    private companion object {
        const val HOME = "home.example"
    }
}
