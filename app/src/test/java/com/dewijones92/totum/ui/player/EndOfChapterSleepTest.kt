package com.dewijones92.totum.ui.player

import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SleepTimer
import com.dewijones92.totum.playback.SleepTimerState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class EndOfChapterSleepTest {

    private val controller = FakePlaybackController()
    private val timer = SleepTimer(controller, CoroutineScope(Dispatchers.Unconfined))
    private val chapters = listOf(Chapter(0.minutes, "Intro"), Chapter(10.minutes, "Middle"))

    @Test
    fun `an item without chapters is not offered an end-of-chapter stop`() {
        assertNull(endOfChapterSleep(emptyList(), timer))
    }

    @Test
    fun `an item with chapters is offered one, and starting it arms the timer`() {
        controller.emitState(
            PlaybackState(
                MediaItemId("ep"),
                "ep",
                null,
                artworkUrl = null,
                isPlaying = true,
                positionMs = 60_000,
                durationMs = 30 * 60_000L,
                speed = 1f,
                chapters = chapters,
            ),
        )

        val offer = endOfChapterSleep(chapters, timer)

        assertEquals(2, offer?.chapters)
        offer?.start?.invoke()
        assertEquals(SleepTimerState.AtEndOfChapter("Intro"), timer.state.value)
        timer.cancel()
    }
}
