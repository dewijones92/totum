package com.dewijones92.totum.ytdlp

import com.dewijones92.totum.common.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaRulesTest {

    private fun format(
        id: String,
        hasVideo: Boolean,
        hasAudio: Boolean,
        width: Int? = null,
        height: Int? = null,
        url: String? = "https://cdn.example.com/$id",
        size: Long? = 1_000,
        language: String? = null,
    ) = MediaFormat(
        formatId = id,
        container = "mp4",
        width = width,
        height = height,
        hasVideo = hasVideo,
        hasAudio = hasAudio,
        fileSizeBytes = size,
        url = url,
        language = language,
    )

    private fun metadata(vararg formats: MediaFormat) = MediaMetadata(
        id = "abc",
        title = "A video",
        uploader = null,
        durationSeconds = 10,
        thumbnailUrl = null,
        formats = formats.toList(),
    )

    @Test
    fun `an audio-only format cannot claim a picture size`() {
        val refusal = assertThrows(IllegalArgumentException::class.java) {
            format("140", hasVideo = false, hasAudio = true, width = 640, height = 360)
        }

        assertEquals("audio-only formats cannot have video dimensions", refusal.message)
    }

    @Test
    fun `a progress report cannot name more bytes downloaded than the total`() {
        val refusal = assertThrows(IllegalArgumentException::class.java) {
            DownloadEvent.Progress(bytesDownloaded = 200, totalBytes = 100, etaSeconds = null)
        }

        assertEquals("totalBytes must be at least bytesDownloaded when known", refusal.message)
        assertThrows(IllegalArgumentException::class.java) {
            DownloadEvent.Progress(bytesDownloaded = -1, totalBytes = null, etaSeconds = null)
        }
    }

    @Test
    fun `the best audio url is the biggest audio-only stream that has an address`() {
        val url = metadata(
            format("small", hasVideo = false, hasAudio = true, size = 100),
            format("big", hasVideo = false, hasAudio = true, size = 900),
            format("no-address", hasVideo = false, hasAudio = true, size = 5_000, url = null),
            format("muxed", hasVideo = true, hasAudio = true, width = 1280, height = 720, size = 9_000),
        ).bestAudioUrl()

        assertEquals(HttpUrl.of("https://cdn.example.com/big"), url)
    }

    @Test
    fun `there is no best audio url when nothing audio-only can be fetched`() {
        assertNull(metadata(format("video", hasVideo = true, hasAudio = false, width = 1, height = 1)).bestAudioUrl())
    }

    @Test
    fun `with no language wanted, a video that labels none offers no audio menu`() {
        val tracks = metadata(format("140", hasVideo = false, hasAudio = true)).audioTracks()

        assertTrue(tracks.isEmpty())
    }

    @Test
    fun `with no language wanted, labelled tracks are still listed once each`() {
        val tracks = metadata(
            format("en", hasVideo = false, hasAudio = true, language = "en"),
            format("en-big", hasVideo = false, hasAudio = true, language = "en", size = 5_000),
            format("hi", hasVideo = false, hasAudio = true, language = "hi"),
        ).audioTracks()

        assertEquals(setOf("en", "hi"), tracks.mapNotNull { it.languageCode }.toSet())
        assertEquals(2, tracks.size)
    }
}
