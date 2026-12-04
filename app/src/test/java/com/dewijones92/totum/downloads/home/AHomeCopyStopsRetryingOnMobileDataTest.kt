package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.Connectivity
import com.dewijones92.totum.data.download.DefaultDownloadManager
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.download.Signal
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class AHomeCopyStopsRetryingOnMobileDataTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val watch = HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")
    private val video = PlayableItem(
        MediaItem(MediaItemId("abcdefghijk"), SourceId("s"), "A film", publishedAt = null, duration = null),
        PlayHandle.Video(watch),
    )
    private val tokens = OAuthTokens(AccessToken("a"), RefreshToken("r"), 9)

    private class Network(initial: Signal) : Connectivity {
        private val signal = MutableStateFlow(initial)

        fun go(next: Signal) {
            signal.value = next
        }

        override fun now(): Signal = signal.value

        override fun changes(): Flow<Signal> = signal
    }

    private fun job() = HomeJob(
        "abcdefghijk",
        video.toBackup(),
        HomeJobState.DONE,
        audioOnly = true,
        bytes = 5,
        totalBytes = 10
    )

    @Test
    fun `a copy from the Pi that fails once the phone leaves Wi-Fi waits for Wi-Fi, not mobile data`() =
        runTest {
            val network = Network(Signal(online = true, metered = false))
            var asked = 0
            val strategy = DownloadStrategy { _, target, _ ->
                asked++
                if (asked == 1) {
                    flowOf(DownloadState.Downloading(1_700, 4_000), DownloadState.Failed("Read timed out"))
                } else {
                    flowOf(DownloadState.Downloaded(target.absolutePath, audioOnly = true))
                }
            }
            val downloads = DefaultDownloadManager(
                temp.newFolder(),
                JsonDownloadStore(temp.newFile()),
                strategy,
                backgroundScope,
                connectivity = network,
                clockMs = { testScheduler.currentTime },
            )
            val api = FakeHomeApi().also { it.listed = listOf(job()) }
            val home = HomeDownloads(
                api,
                PhoneSide(
                    { tokens },
                    { listOf(PhoneDecoder("avc", 1080, true)) },
                    { !network.now().metered },
                    copyOnWifi = { true }
                ),
                downloads,
                Operations(),
                NoHomeNotices,
                backgroundScope,
                Pacing(pollMs = 1),
            )

            home.refresh("Wi-Fi")
            runCurrent()
            assertEquals("the copy started on Wi-Fi", 1, asked)

            network.go(Signal(online = true, metered = true))
            advanceTimeBy(FIVE_MINUTES_MS)
            runCurrent()

            assertEquals("it must not have retried over mobile data", 1, asked)
            val phase = (downloads.observeDownloads().first()[video.item.id] as DownloadState.Downloading).phase
            assertTrue("expected WaitingForWifi but was $phase", phase is DownloadPhase.WaitingForWifi)

            network.go(Signal(online = true, metered = false))
            advanceTimeBy(FIVE_MINUTES_MS)
            runCurrent()

            assertEquals("back on Wi-Fi it goes on by itself", 2, asked)
        }

    private companion object {
        const val FIVE_MINUTES_MS = 5 * 60_000L
    }
}
