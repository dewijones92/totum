package com.dewijones92.totum.cast

import com.dewijones92.totum.cast.AfterTheMove.NOTHING
import com.dewijones92.totum.cast.AfterTheMove.REPLAY
import com.dewijones92.totum.cast.AfterTheMove.REPLAY_UNLESS_RIGHT
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.playback.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Test

class AfterTheMoveTest {

    private val video = PlaybackState(
        itemId = MediaItemId("one"),
        title = "Tin boat",
        artist = null,
        artworkUrl = null,
        kind = MediaKind.VIDEO,
        isPlaying = true,
        positionMs = 5_000,
        durationMs = 60_000,
        speed = 1f,
    )
    private val sound = video.copy(kind = MediaKind.PODCAST)

    /** To a TV, to a TV from the page's other file, and back to the phone. */
    private fun answers(state: PlaybackState) = listOf(
        afterTheMove(state, onTv = true, otherFile = false),
        afterTheMove(state, onTv = true, otherFile = true),
        afterTheMove(state, onTv = false, otherFile = true),
    )

    @Test
    fun `a song from the page's other file is always replayed for a TV, and the rest is as it was`() {
        assertEquals(listOf(REPLAY_UNLESS_RIGHT, REPLAY, REPLAY), answers(video))
        assertEquals(listOf(NOTHING, REPLAY, NOTHING), answers(sound))
        assertEquals(listOf(NOTHING, NOTHING, NOTHING), answers(video.copy(hasEnded = true)))
        assertEquals(listOf(NOTHING, NOTHING, NOTHING), answers(sound.copy(hasEnded = true)))
        assertEquals(NOTHING, afterTheMove(video.copy(live = true), onTv = true, otherFile = false))
    }
}
