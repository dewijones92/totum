package com.dewijones92.totum.playback

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.SilentWav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

class MarkedUnplayedGoesBackToTheStartTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container get() = (context.applicationContext as TotumApplication).container
    private val controller get() = container.playbackController
    private val queue get() = container.playbackQueue
    private val progress get() = container.playbackProgressStore

    private val id = MediaItemId("put-me-back")

    @Before
    fun emptyTheQueue() = runBlocking(Dispatchers.Main) {
        await("the media controller to connect") { controller.player != null }
        controller.setSkipSilence(false)
        clear()
    }

    @After
    fun tearDown() = runBlocking(Dispatchers.Main) { clear() }

    private suspend fun clear() {
        queue.clear()
        controller.player?.stop()
        controller.player?.clearMediaItems()
        progress.setPlayed(id, played = false)
    }

    @Test
    fun aPausedItemGoesToTheStartAndNothingSavesItsOldPlaceAgain() = runBlocking(Dispatchers.Main) {
        playToHalfway()
        controller.togglePlayPause()
        await("the pause") { controller.state.value?.isPlaying == false }

        container.progressByHand.setPlayed(id, played = false)
        await("the player to be at the start") { (controller.player?.currentPosition ?: HALFWAY_MS) < NEAR_START_MS }
        delay(LONGER_THAN_A_SAVE_TAKES_MS)

        assertFalse("it must stay paused", controller.state.value?.isPlaying == true)
        assertEquals(PlayState.Unplayed, progress.playState(id))
    }

    @Test
    fun aPlayingItemPlaysOnFromTheStartAndLaterSavesItsNewPlace() = runBlocking(Dispatchers.Main) {
        playToHalfway()

        container.progressByHand.setPlayed(id, played = false)
        await("the player to be at the start") { (controller.player?.currentPosition ?: HALFWAY_MS) < NEAR_START_MS }
        delay(LONGER_THAN_A_SAVE_TAKES_MS)

        assertTrue("it must play on", controller.state.value?.isPlaying == true)
        assertEquals("no old place and no row at 0", PlayState.Unplayed, progress.playState(id))

        await("the new place to be saved") { progress.playState(id) is PlayState.InProgress }
        assertTrue(
            "the place saved is the new one: ${progress.resumePositionMs(id)}",
            (progress.resumePositionMs(id) ?: HALFWAY_MS) < HALFWAY_MS / 2,
        )
    }

    private suspend fun playToHalfway() {
        queue.playNow(item())
        await("it to play") { controller.state.value?.itemId == id && controller.state.value?.isPlaying == true }
        controller.seekTo(HALFWAY_MS)
        await("halfway to be saved") { (progress.resumePositionMs(id) ?: 0L) >= HALFWAY_MS }
    }

    private suspend fun await(what: String, holds: suspend () -> Boolean) {
        val held = withTimeoutOrNull(TIMEOUT_MS) {
            while (!holds()) delay(POLL_MS)
            true
        }
        assertEquals("waited ${TIMEOUT_MS}ms for $what", true, held)
    }

    private fun item() = PlayableItem(
        item = MediaItem(
            id = id,
            sourceId = SourceId("test"),
            title = "put me back",
            publishedAt = null,
            duration = null,
            mediaUrl = null,
        ),
        handle = PlayHandle.Podcast(
            File(context.cacheDir, "put-me-back.wav").apply { writeBytes(SilentWav.bytes(MEDIA_SECONDS)) }.absolutePath,
        ),
    )

    private companion object {
        const val MEDIA_SECONDS = 120
        const val HALFWAY_MS = 60_000L
        const val NEAR_START_MS = 5_000L
        const val LONGER_THAN_A_SAVE_TAKES_MS = 1_500L
        const val TIMEOUT_MS = 20_000L
        const val POLL_MS = 50L
    }
}
