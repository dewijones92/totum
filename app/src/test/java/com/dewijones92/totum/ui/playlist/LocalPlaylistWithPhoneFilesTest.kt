package com.dewijones92.totum.ui.playlist

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PhoneMediaEntry
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LocalPlaylistWithPhoneFilesTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After fun resetMainDispatcher() = Dispatchers.resetMain()

    private fun phoneItem(kind: PhoneMediaKind, path: String, title: String): MediaItem =
        PhoneMediaEntry(
            kind = kind,
            key = PhoneMediaIds.keyOf("f-1", path),
            title = title,
            path = path,
            uri = "content://x/1",
        ).toPlayableOrNull()!!.item

    private fun video(id: String) = PlayableItem(
        item = MediaItem(MediaItemId(id), SourceId("ch"), id, publishedAt = null, duration = null),
        handle = PlayHandle.Video(HttpUrl.of("https://youtube.com/watch?v=$id")),
    )

    @Test
    fun `a playlist with a phone song, a phone film and a web video plays as one queue group`() = runTest(dispatcher) {
        val store = InMemoryLocalPlaylistStore()
        val id = store.create("Car rides")
        val song = phoneItem(PhoneMediaKind.AUDIO, "/storage/emulated/0/Music/ants.m4a", "Five Hungry Ants")
        val film = phoneItem(PhoneMediaKind.VIDEO, "/storage/emulated/0/Movies/trip.mp4", "The trip")
        listOf(song, film).forEach { store.addItem(id, it.toPlayableOrNull()!!) }
        store.addItem(id, video("abcdefghijk"))
        val controller = FakePlaybackController()
        val queue = PlaybackQueue(
            controller,
            VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            CoroutineScope(dispatcher),
            InMemoryQueueStore(),
        )
        val vm = LocalPlaylistDetailViewModel(
            id = id,
            store = store,
            queue = queue,
            downloads = FakeDownloadManager(),
            playlistRemovals = PlaylistRemovals(store, backgroundScope) { _, _ -> },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.items.collect { } }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.name.collect { } }
        advanceUntilIdle()

        vm.playAll(PlayPlacement.END)
        advanceUntilIdle()

        val entries = queue.state.value.entries
        assertEquals(
            listOf(song.id.value, film.id.value, "abcdefghijk"),
            entries.map { it.item.item.id.value },
        )
        assertEquals(setOf(id.value), entries.mapNotNull { it.group?.id }.toSet())
        assertEquals(setOf("Car rides"), entries.mapNotNull { it.group?.title }.toSet())
        assertEquals(
            PlayHandle.LocalVideo("/storage/emulated/0/Movies/trip.mp4"),
            entries[1].item.handle,
        )
        assertEquals(3, store.observeItems(id).first().size)
        assertTrue(song.id.value.startsWith("phone:audio:"))
    }

    @Test
    fun `any phone item, picked or listed, is accepted by the playlist as a playable file`() {
        val song = phoneItem(PhoneMediaKind.AUDIO, "/storage/emulated/0/Music/ants.m4a", "Five Hungry Ants")

        val playable = song.toPlayableOrNull()

        assertEquals(PlayHandle.Podcast(localPath = "/storage/emulated/0/Music/ants.m4a"), playable?.handle)
    }
}
