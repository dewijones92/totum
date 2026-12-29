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

/**
 * A sound the app fetched by itself failed for some other reason, and only now would a film come for it. Trying many
 * rows again at once says nothing about this one, so the film is still stopped (ADR 345).
 */
class OnlyATapOnTheRowIsAYesToAFilmTest {

    @get:Rule val temp = TemporaryFolder()

    private val address = HttpUrl.of("https://x.test/made-up")
    private val id = MediaItemId("a")
    private val talk = PlayableItem(
        MediaItem(id, SourceId("s"), "Made up", publishedAt = null, duration = 40.minutes, mediaUrl = address),
        PlayHandle.Video(address),
    )
    private val store = InMemoryDownloadStore()
    private var full = true
    private val strategy = DownloadStrategy { _, target, _ ->
        if (full) {
            flowOf(DownloadState.Failed("No space left on device"))
        } else {
            flowOf(DownloadState.Downloading(1, 900_000_000), DownloadState.Downloaded(target.absolutePath, true))
        }
    }

    /** What the row says after [act], in a manager of its own: each one reads the notes file again, as a start does. */
    private suspend fun TestScope.after(act: suspend DownloadManager.() -> Unit): DownloadState {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
        val manager = DefaultDownloadManager(temp.root, store, strategy, scope)
        manager.act()
        runCurrent()
        return manager.observeDownloads().first().getValue(id).also { scope.cancel() }
    }

    private suspend fun TestScope.theAppFetchesItAndTheDiskIsFull() {
        val state = after { withDownloadOrigin(DownloadOrigin.AUTOMATIC) { download(talk, audioOnly = true) } }
        assertEquals("No space left on device", (state as DownloadState.Failed).reason)
        full = false
    }

    private fun assertStopped(state: DownloadState) =
        assertEquals("ended as $state", DownloadFailureCause.TOO_BIG_FOR_SOUND, (state as? DownloadState.Failed)?.cause)

    @Test
    fun `try all again looks for the sound and fetches no film, also after a restart`() = runTest {
        theAppFetchesItAndTheDiskIsFull()

        assertStopped(after { retryAll(listOf(id)) })
        assertStopped(after { retryAll(listOf(id)) })
        assertStopped(after { retryMany(listOf(id)) })
    }

    @Test
    fun `a tap on the row itself fetches it, whatever was tried before`() = runTest {
        theAppFetchesItAndTheDiskIsFull()
        assertStopped(after { retryAll(listOf(id)) })

        val state = after { retry(id) }

        assertTrue("ended as $state", state is DownloadState.Downloaded)
    }

    @Test
    fun `what a person asked for stays asked for when it is tried again with the others`() = runTest {
        after { download(talk, audioOnly = true) }
        full = false

        val state = after { retryAll(listOf(id)) }

        assertTrue("ended as $state", state is DownloadState.Downloaded)
    }
}
