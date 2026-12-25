package com.dewijones92.totum.playback

import androidx.core.net.toUri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSpec
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.sabr.SabrFormat
import com.dewijones92.totum.sabr.SabrSession
import com.dewijones92.totum.sabr.SabrSessions
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The first-sound line counts the streams opened, and a SABR stream never passes the playback cache that counts. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class ASabrStreamIsCountedWhenItOpensTest {

    @Before
    fun registerASession() {
        forgetEverything()
        SabrSessions.register(
            VIDEO,
            SabrSession(
                streamingUrl = "https://sabr.test/videoplayback",
                ustreamerConfig = byteArrayOf(1),
                audio = SabrFormat(AUDIO_ITAG, 1L),
                video = SabrFormat(VIDEO_ITAG, 2L, contentLength = 1_000L),
                durationMs = 600_000,
            ),
        )
    }

    @After
    fun forgetEverything() {
        SabrSessions.clear()
        forgetLiveSabrStreams()
    }

    @Test
    fun everyOpenOfASabrStreamCountsAlsoWhenItIsOpenedAgain() {
        val before = PlaybackCacheReport.opens()
        val factory = SabrDataSourceFactory { ByteArrayDataSource(ByteArray(1)) }

        listOf(AUDIO_ITAG, VIDEO_ITAG, VIDEO_ITAG).forEach { itag ->
            val source = factory.createDataSource()
            source.open(DataSpec(checkNotNull(SabrSessions.uriFor(VIDEO, itag)).toUri()))
            source.close()
        }

        assertEquals(3L, PlaybackCacheReport.opens() - before)
    }

    private companion object {
        const val VIDEO = "aaaaaaaaaaa"
        const val AUDIO_ITAG = 251
        const val VIDEO_ITAG = 247
    }
}
