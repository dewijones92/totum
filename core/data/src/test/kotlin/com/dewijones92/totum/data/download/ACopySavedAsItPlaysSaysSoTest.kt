package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StreamTee
import com.dewijones92.totum.domain.TeeOutcome
import com.dewijones92.totum.domain.TeeProgress
import com.dewijones92.totum.domain.WhatCame
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ACopySavedAsItPlaysSaysSoTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val item = MediaItem(
        id = MediaItemId("ep-1"),
        sourceId = SourceId("feed-1"),
        title = "Episode",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/ep-1.mp3"),
    )

    private val told = mutableListOf<DownloadState>()
    private val goOn = CompletableDeferred<Unit>()
    private val came = WhatCame(DownloadRoute.FROM_THE_STREAM, FetchedFormat(Carries.SOUND, sizeBytes = 58))
    private val saved = DownloadState.Downloading(20, 58, DownloadPhase.BehindThePlayer, came)

    private suspend fun TestScope.playing(then: suspend (TeeProgress) -> TeeOutcome): DownloadManager {
        val tee = object : StreamTee {
            override fun canTee(itemId: String) = true

            override suspend fun complete(
                itemId: String,
                target: File,
                mayFetch: () -> Boolean,
                progress: TeeProgress,
            ): TeeOutcome {
                progress.held(10, 58, behindThePlayer = false)
                progress.held(20, 58, behindThePlayer = true)
                goOn.await()
                return then(progress)
            }
        }
        val onItsOwn = DownloadStrategy { _, _, _ ->
            flow {
                emit(DownloadState.Downloading(0, null))
                awaitCancellation()
            }
        }
        val strategy = TeeDownloadStrategy(onItsOwn, tee)
        val manager = DefaultDownloadManager(
            tempFolder.root,
            InMemoryDownloadStore(),
            strategy,
            backgroundScope,
            nowMs = { testScheduler.currentTime },
        )
        backgroundScope.launch { manager.events().collect { told += it.state } }
        runCurrent()
        manager.download(item, audioOnly = true)
        runCurrent()
        return manager
    }

    private suspend fun TestScope.assertSays(expected: DownloadState, manager: DownloadManager) {
        runCurrent()
        assertEquals("the row and the Downloads page", expected, manager.observe(item.id).first())
        assertEquals("the notification", expected, told.last())
    }

    @Test
    fun `the row and the notification say so at once, though another report came in the same second`() = runTest {
        assertSays(saved, playing { awaitCancellation() })
    }

    @Test
    fun `they stop saying so at once when the copy no longer waits for the player`() = runTest {
        val manager = playing { progress ->
            progress.held(20, 58, behindThePlayer = false)
            awaitCancellation()
        }

        goOn.complete(Unit)

        assertSays(DownloadState.Downloading(20, 58, came = came), manager)
    }

    @Test
    fun `they never say so of a download on its own, not even before its first byte`() = runTest {
        val manager = playing { TeeOutcome.Failed("the connection broke") }
        assertSays(saved, manager)

        goOn.complete(Unit)

        assertSays(DownloadState.Downloading(0, null), manager)
    }
}
