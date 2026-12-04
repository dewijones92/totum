package com.dewijones92.totum.durations

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.video.LengthCheck
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class LengthsFromPlaybackTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val id = MediaItemId("vid00000001")
    private val row = MediaItem(
        id = id,
        sourceId = SourceId("channel:rss"),
        title = "A video",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=${id.value}"),
    )
    private val written = mutableListOf<MediaItem>()
    private val asked = mutableListOf<String>()

    private fun playing(durationMs: Long?, live: Boolean = false) = PlaybackState(
        itemId = id,
        title = "A video",
        artist = null,
        artworkUrl = null,
        isPlaying = true,
        positionMs = 0,
        durationMs = durationMs,
        speed = 1f,
        wantsToPlay = true,
        live = live,
    )

    private fun backfillIn(scope: CoroutineScope) = LengthBackfill(
        lengths = VideoLengths(
            File(folder.root, "lengths.json"),
            ask = {
                asked += it.id.value
                LengthCheck.Unknown("not used")
            },
        ),
        free = { null },
        unmetered = { true },
        onLearned = { written += it },
        scope = scope,
        gate = CoroutineName("gate"),
        io = EmptyCoroutineContext,
    )

    @Test
    fun `the length the player reports for a row with none is written back, without asking YouTube`() = runTest {
        val state = MutableStateFlow<PlaybackState?>(null)
        val backfill = backfillIn(backgroundScope)
        LengthsFromPlayback(state, { row }, backfill, backgroundScope).start()
        runCurrent()

        state.value = playing(durationMs = 1_320_000)
        eventually("the write-back") { written.size == 1 }

        assertEquals(listOf(22.minutes), written.map { it.duration })
        assertEquals(22.minutes, backfill.known.value[id.value])
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `a position tick on the same item does not write it again`() = runTest {
        val state = MutableStateFlow<PlaybackState?>(null)
        LengthsFromPlayback(state, { row }, backfillIn(backgroundScope), backgroundScope).start()
        runCurrent()

        state.value = playing(durationMs = 600_000)
        eventually("the write-back") { written.size == 1 }
        state.value = playing(durationMs = 600_000).copy(positionMs = 5_000)
        quiet { written.size }

        assertEquals(1, written.size)
    }

    @Test
    fun `a live stream and an unknown length teach nothing`() = runTest {
        val state = MutableStateFlow<PlaybackState?>(null)
        LengthsFromPlayback(state, { row }, backfillIn(backgroundScope), backgroundScope).start()
        runCurrent()

        state.value = playing(durationMs = 30_000, live = true)
        quiet { written.size }
        state.value = playing(durationMs = null)
        quiet { written.size }

        assertTrue(written.isEmpty())
    }

    @Test
    fun `a row that already has a length is left alone`() = runTest {
        val state = MutableStateFlow<PlaybackState?>(null)
        val known = row.copy(duration = 90.seconds)
        LengthsFromPlayback(state, { known }, backfillIn(backgroundScope), backgroundScope).start()
        runCurrent()

        state.value = playing(durationMs = 600_000)
        quiet { written.size }

        assertTrue(written.isEmpty())
    }

    @Test
    fun `a playing item that is not in the queue is logged, not written`() = runTest {
        val state = MutableStateFlow<PlaybackState?>(null)
        LengthsFromPlayback(state, { null }, backfillIn(backgroundScope), backgroundScope).start()
        runCurrent()

        state.value = playing(durationMs = 600_000)
        quiet { written.size }

        assertTrue(written.isEmpty())
    }
}
