package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.cause
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.time.Duration.Companion.minutes

/** The size brake looks at videos only: a podcast's own file is the only one there is, however big it is (ADR 345). */
class APodcastIsNeverAFilmInDisguiseTest {

    @get:Rule val temp = TemporaryFolder()

    private val address = HttpUrl.of("https://x.test/made-up")

    private fun itemOf(handle: PlayHandle) = PlayableItem(
        MediaItem(
            MediaItemId("a"),
            SourceId("s"),
            "Made up",
            publishedAt = null,
            duration = 40.minutes,
            mediaUrl = address,
        ),
        handle,
    )

    private suspend fun TestScope.fetched(handle: PlayHandle, origin: DownloadOrigin): DownloadState {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val big = DownloadStrategy { _, target, _ ->
            flowOf(DownloadState.Downloading(1, 900_000_000), DownloadState.Downloaded(target.absolutePath, true))
        }
        val manager = DefaultDownloadManager(temp.newFolder(), InMemoryDownloadStore(), big, scope)
        val item = itemOf(handle)
        withDownloadOrigin(origin) { manager.download(item, audioOnly = true) }
        runCurrent()
        return manager.observeDownloads().first().getValue(item.item.id).also { scope.cancel() }
    }

    @Test
    fun `a podcast of 900 MB is fetched by the queue as ever`() = runTest {
        val state = fetched(PlayHandle.Podcast(), DownloadOrigin.AUTOMATIC)

        assertTrue("ended as $state", state is DownloadState.Downloaded)
    }

    @Test
    fun `a video's sound of that size is not, unless a person asked for it`() = runTest {
        val byItself = fetched(PlayHandle.Video(address), DownloadOrigin.AUTOMATIC)
        assertEquals(DownloadFailureCause.TOO_BIG_FOR_SOUND, (byItself as DownloadState.Failed).cause)

        listOf(DownloadOrigin.HAND, DownloadOrigin.WIFI_ONLY).forEach { origin ->
            val asked = fetched(PlayHandle.Video(address), origin)
            assertTrue("$origin ended as $asked", asked is DownloadState.Downloaded)
        }
    }
}
