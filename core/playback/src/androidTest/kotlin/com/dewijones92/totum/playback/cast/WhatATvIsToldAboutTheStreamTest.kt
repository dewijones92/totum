package com.dewijones92.totum.playback.cast

import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.SilenceCuttingAudioProcessor
import com.dewijones92.totum.playback.VolumeBoost
import com.google.android.gms.cast.MediaInfo
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** What a Chromecast is told about an item, by the real converter of Media3 and the real Cast library. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class WhatATvIsToldAboutTheStreamTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun sent(): MediaInfo {
        val streams = CastStreams(
            context = context,
            boost = { VolumeBoost.OFF },
            skipSilence = { false },
            newCutter = { SilenceCuttingAudioProcessor() },
            host = CastHost(context),
            tvs = CastStatus { },
        )
        val item = MediaItem.Builder()
            .setMediaId("an-episode")
            .setUri("https://podcasts.example/episode.mp3")
            .setMimeType(MimeTypes.AUDIO_MPEG)
            .build()
        return try {
            checkNotNull(TotumCastConverter(streams).toMediaQueueItem(item).media)
        } finally {
            streams.stopAll()
        }
    }

    /** By this the item is known again on a TV when a link that broke is back (ADR 336). */
    @Test
    fun theTvIsToldTotumsOwnIdOfTheItem() {
        assertEquals("an-episode", sent().contentId)
    }

    @Test
    fun aKnownDifferenceSinceMedia3x1x11TheTvIsNotToldThatAnEpisodeIsARecording() {
        assertEquals(
            "1.10.1 said STREAM_TYPE_BUFFERED for everything; what a TV does without it needs a real cast",
            MediaInfo.STREAM_TYPE_INVALID,
            sent().streamType,
        )
    }
}
