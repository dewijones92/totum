package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StreamTee
import com.dewijones92.totum.domain.TeeOutcome
import com.dewijones92.totum.domain.TeeProgress
import com.dewijones92.totum.domain.WhatCame
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TeeDownloadStrategyTest {

    private val watch = HttpUrl.of("https://www.youtube.com/watch?v=abc123")
    private val item = PlayableItem(
        MediaItem(MediaItemId("abc123"), SourceId("s"), "t", publishedAt = null, duration = null, mediaUrl = watch),
        PlayHandle.Video(watch),
    )
    private val target = File("target.media")
    private var fallbackCalls = 0
    private val fallback = DownloadStrategy { _, _, _ ->
        fallbackCalls++
        flowOf(DownloadState.Downloaded("/own/download.media", audioOnly = true))
    }

    private class FakeTee(var teeable: Boolean, var outcome: TeeOutcome) : StreamTee {
        var completed = 0
        override fun canTee(itemId: String) = teeable
        override suspend fun complete(
            itemId: String,
            target: File,
            mayFetch: () -> Boolean,
            progress: TeeProgress,
        ): TeeOutcome {
            completed++
            progress.held(10, 100, behindThePlayer = false)
            progress.held(43, 100, behindThePlayer = true)
            return outcome
        }
    }

    @Test
    fun `audio of an item streaming through the cache is made from those bytes, with no download`() = runTest {
        val tee = FakeTee(true, TeeOutcome.Completed(bytes = 100, teeNetworkBytes = 60, streamNetworkBytes = 100))
        val states = TeeDownloadStrategy(fallback, tee).download(item, target, audioOnly = true).toList()

        assertEquals(0, fallbackCalls)
        assertEquals(1, tee.completed)
        assertEquals(DownloadState.Downloaded(target.absolutePath, audioOnly = true), states.last())
        val came = WhatCame(DownloadRoute.FROM_THE_STREAM, FetchedFormat(Carries.SOUND, sizeBytes = 100))
        assertEquals(
            "the progress, where the bytes come from, and that the rest comes as it plays",
            listOf(
                DownloadState.Downloading(10, 100, came = came),
                DownloadState.Downloading(43, 100, DownloadPhase.BehindThePlayer, came = came),
            ),
            states.filterIsInstance<DownloadState.Downloading>().filter { it.downloadedBytes > 0 },
        )
    }

    @Test
    fun `the log tells what the download fetched from what the player had already brought`() = runTest {
        Breadcrumbs.clear()
        val tee = FakeTee(true, TeeOutcome.Completed(bytes = 100, teeNetworkBytes = 40, streamNetworkBytes = 100))

        TeeDownloadStrategy(fallback, tee).download(item, target, audioOnly = true).toList()

        val said = Breadcrumbs.snapshot().map { it.message }.single { "made its download" in it }
        assertTrue(said, "40 fetched by the download itself and 60 already there from the player" in said)
    }

    @Test
    fun `an item that is not streaming through the cache downloads on its own`() = runTest {
        val tee = FakeTee(false, TeeOutcome.Failed("unused"))
        val states = TeeDownloadStrategy(fallback, tee).download(item, target, audioOnly = true).toList()

        assertEquals(1, fallbackCalls)
        assertEquals(0, tee.completed)
        assertEquals(DownloadState.Downloaded("/own/download.media", audioOnly = true), states.last())
    }

    @Test
    fun `a video download is never made from the audio stream`() = runTest {
        val tee = FakeTee(true, TeeOutcome.Completed(100, 60, 100))
        TeeDownloadStrategy(fallback, tee).download(item, target, audioOnly = false).toList()

        assertEquals(1, fallbackCalls)
        assertEquals(0, tee.completed)
    }

    @Test
    fun `when the stream's bytes cannot be used the download falls back to its own`() = runTest {
        val tee = FakeTee(true, TeeOutcome.Failed("403"))
        val states = TeeDownloadStrategy(fallback, tee).download(item, target, audioOnly = true).toList()

        assertEquals(1, tee.completed)
        assertEquals(1, fallbackCalls)
        assertEquals(DownloadState.Downloaded("/own/download.media", audioOnly = true), states.last())
    }
}
