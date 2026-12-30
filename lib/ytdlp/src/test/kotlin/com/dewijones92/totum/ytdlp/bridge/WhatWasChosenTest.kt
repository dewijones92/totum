package com.dewijones92.totum.ytdlp.bridge

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.ytdlp.DownloadEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class WhatWasChosenTest {

    @Test
    fun `every fact the bridge tells arrives as a typed one`() {
        val told = parseChosen(
            """
            {"id": "18", "carries": "film", "ext": "mp4", "vcodec": "avc1.42001E", "acodec": "mp4a.40.2", "kbps": 512,
             "height": 360, "bytes": 1050000000, "language": "en", "seconds": 2580,
             "offered": {"sound": 0, "film": 3, "picture": 14}}
            """,
        )

        val film = FetchedFormat(
            Carries.FILM,
            "18",
            "mp4",
            "mp4a.40.2",
            "avc1.42001E",
            kbps = 512,
            height = 360,
            sizeBytes = 1_050_000_000,
            language = "en",
            lengthSeconds = 2580,
        )
        assertEquals(DownloadEvent.Chosen(film, OfferedFormats(sounds = 0, films = 3, pictures = 14)), told)
    }

    @Test
    fun `a fact nobody told is not known, never nought or none`() {
        val told = parseChosen(
            """{"id": "0", "carries": "sound", "ext": null, "vcodec": "none", "acodec": null, "kbps": null,
                "height": null, "bytes": 0, "language": null, "seconds": null, "offered": null}""",
        )

        assertEquals(DownloadEvent.Chosen(FetchedFormat(Carries.SOUND, "0"), offered = null), told)
    }

    @Test
    fun `a failure says what there was only when nothing of it fitted`() {
        fun failed(more: String) = parseDownloadCompletion(
            HttpUrl.of("https://x.test/v"),
            """{"ok": false, "kind": "extractor", "detail": "Requested format is not available"$more}""",
        ) { File(it) } as DownloadEvent.Failed

        val offered = failed(""", "none_fitted": {"sound": 0, "film": 3, "picture": 0}""").noneFitted
        assertEquals(OfferedFormats(0, 3, 0), offered)
        assertNull(failed(""", "none_fitted": null""").noneFitted)
        assertNull(failed("").noneFitted)
    }
}
