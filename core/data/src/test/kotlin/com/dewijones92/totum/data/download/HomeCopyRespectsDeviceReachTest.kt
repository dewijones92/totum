package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HomeCopyRespectsDeviceReachTest {

    @get:Rule
    val folder: TemporaryFolder = TemporaryFolder()

    private val video = PlayableItem(
        MediaItem(MediaItemId("abcdefghijk"), SourceId("s"), "Sample clip", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")),
    )
    private val homeUrl = HttpUrl.of("https://home.test/fetch/files/abcdefghijk")

    private class RecordingStrategy(private val tag: String, private val log: MutableList<String>) : DownloadStrategy {
        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> =
            download(item, target, audioOnly, null)

        override fun download(
            item: PlayableItem,
            target: File,
            audioOnly: Boolean,
            maxHeight: Int?,
        ): Flow<DownloadState> {
            log += "$tag:${maxHeight ?: "best"}"
            return flowOf(DownloadState.Downloaded(target.absolutePath, audioOnly = audioOnly))
        }
    }

    @Test
    fun `a tablet that reaches 1080p fetches 1080p instead of copying a 4K file from home`() = runTest {
        val log = mutableListOf<String>()
        val strategy = HomeCopyFirst(
            atHome = { HomeCopy(homeUrl, audioOnly = false, height = 2160) },
            http = RecordingStrategy("home", log),
            next = RecordingStrategy("web", log),
            deviceBestHeight = { 1080 },
        )

        strategy.download(video, folder.newFile("out.mp4"), audioOnly = false, maxHeight = null).toList()

        assertEquals(listOf("web:1080"), log)
    }

    @Test
    fun `a tablet still copies from home when the home copy fits its reach`() = runTest {
        val log = mutableListOf<String>()
        val strategy = HomeCopyFirst(
            atHome = { HomeCopy(homeUrl, audioOnly = false, height = 1080) },
            http = RecordingStrategy("home", log),
            next = RecordingStrategy("web", log),
            deviceBestHeight = { 1080 },
        )

        strategy.download(video, folder.newFile("out2.mp4"), audioOnly = false, maxHeight = null).toList()

        assertEquals(listOf("home:best"), log)
    }

    @Test
    fun `an uncapped phone copies a 4K file from home directly`() = runTest {
        val log = mutableListOf<String>()
        val strategy = HomeCopyFirst(
            atHome = { HomeCopy(homeUrl, audioOnly = false, height = 2160) },
            http = RecordingStrategy("home", log),
            next = RecordingStrategy("web", log),
            deviceBestHeight = { null },
        )

        strategy.download(video, folder.newFile("out3.mp4"), audioOnly = false, maxHeight = null).toList()

        assertEquals(listOf("home:best"), log)
    }

    @Test
    fun `a film that comes in one size is copied from home whatever the tablet reaches`() = runTest {
        val log = mutableListOf<String>()
        val larger = mutableListOf<LargerThanAsked>()
        val film = PlayableItem(
            video.item.copy(mediaUrl = HttpUrl.of("https://home.test/torrent/stream/film.mkv")),
            PlayHandle.Podcast(),
        )
        val strategy = HomeCopyFirst(
            atHome = { HomeCopy(homeUrl, audioOnly = false, height = 2160) },
            http = RecordingStrategy("home", log),
            next = RecordingStrategy("web", log),
            tellLarger = { larger += it },
            deviceBestHeight = { 1080 },
        )

        strategy.download(film, folder.newFile("out4.mp4"), audioOnly = false, maxHeight = null).toList()

        assertEquals(listOf("home:best"), log)
        assertEquals("nobody asked for less, so nothing is said", emptyList<LargerThanAsked>(), larger)
    }
}
