package com.dewijones92.totum.targets

import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.fake.FakePlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MovedWhilePausedTest {

    private val controller = FakePlaybackController()
    private val scope = CoroutineScope(UnconfinedTestDispatcher())
    private val moved = MovedWhilePaused(controller.state)

    private fun play(id: String) = controller.play(
        MediaItem(MediaItemId(id), SourceId("s"), id, publishedAt = null, duration = null),
        MediaKind.PODCAST,
        skipSegments = emptyList(),
        subtitles = emptyList(),
    )

    private fun isMoved(id: String = "a") = moved.isMoved(id, checkNotNull(controller.state.value).positionMs)

    @Test
    fun `only a pause that the item was moved in counts, and playing on forgets it`() {
        moved.follow(scope)
        play("a")
        controller.seekTo(720_000)
        assertEquals("playing", false, isMoved())

        controller.setPlaying(false)
        assertEquals("paused", false, isMoved())
        controller.seekTo(721_000)
        assertEquals("a second is no move, as on a resume", false, isMoved())
        controller.seekTo(900_000)
        assertEquals("scrubbed", true, isMoved())
        assertEquals("another item", false, isMoved("b"))

        controller.setPlaying(true)
        controller.setPlaying(false)
        assertEquals("paused again", false, isMoved())
    }

    @Test
    fun `an app opened on a paused item has not seen it move`() {
        play("a")
        controller.setPlaying(false)
        moved.follow(scope)

        controller.seekTo(900_000)

        assertEquals(false, isMoved())
    }
}
