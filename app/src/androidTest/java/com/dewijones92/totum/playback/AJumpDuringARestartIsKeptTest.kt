package com.dewijones92.totum.playback

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.support.PlaybackWaits
import com.dewijones92.totum.support.SilentWav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

/** The real player and its session: a jump that comes after a start was asked for and before the player has it. */
class AJumpDuringARestartIsKeptTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container = (context.applicationContext as TotumApplication).container
    private val controller = container.playbackController
    private val file = File(context.cacheDir, "jumped.wav")
    private val item = MediaItem(
        id = MediaItemId("jumped"),
        sourceId = SourceId("test"),
        title = "jumped",
        publishedAt = null,
        duration = null,
        mediaUrl = null,
    )

    @Before
    fun itPlays(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        Breadcrumbs.clear()
        file.writeBytes(SilentWav.bytes(SECONDS))
        withTimeoutOrNull(TIMEOUT_MS) { while (controller.player == null) delay(PlaybackWaits.POLL_MS) }
        assertNotNull("the media controller never connected", controller.player)
        controller.setSkipSilence(false)
        container.playbackQueue.clear()
        start(at = 0)
        assertPlaysFrom(0)
    }

    @After
    fun tidy(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        controller.player?.stop()
        controller.player?.clearMediaItems()
        file.delete()
    }

    @Test
    fun itStartsWhereThePersonJumpedTo(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        start(at = PLACE_MS)
        controller.seekTo(JUMP_MS)

        assertStartsAt(JUMP_MS)
        assertPlaysFrom(JUMP_MS)
    }

    @Test
    fun aJumpToTheVeryStartIsNotTheSavedPlace(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        container.playbackProgressStore.save(item.id, SAVED_MS, SECONDS * 1_000L)
        start(at = PLACE_MS)
        controller.seekTo(0)

        assertStartsAt(0)
        assertPlaysFrom(0)
        assertTrue("it went to the saved place", (controller.state.value?.positionMs ?: SAVED_MS) < PLACE_MS)
    }

    /** What a headset, a watch and the notification do. The app's own seeks, such as past a segment, are no jumps. */
    @Test
    fun aJumpFromOutsideTheAppCountsAndOneOfItsOwnDoesNot(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        controller.jumps.during(item.id, "test") {
            controller.player!!.seekTo(PLACE_MS)
            delay(SETTLE_MS)
            assertNull("the app moved it, not a person", controller.jumps.of(item.id))

            withContext(Dispatchers.IO) { PhoneInHand.shell("cmd media_session dispatch fast-forward") }
            val jump = withTimeoutOrNull(TIMEOUT_MS) {
                while (controller.jumps.of(item.id) == null) delay(PlaybackWaits.POLL_MS)
                controller.jumps.of(item.id)
            }

            assertNotNull("the app was not told of the jump. ${trail()}", jump)
            assertTrue("not where it went: $jump", jump!!.toMs >= PLACE_MS + SeekSteps.FORWARD_MS)
        }
    }

    /** The player refuses a jump in an item that it has not opened, so only the memory can keep it. */
    @Test
    fun aJumpAfterAStartThatLoadedNothingIsKept(): Unit = runBlocking<Unit>(Dispatchers.Main) {
        controller.jumps.during(item.id, "test") {
            val nothing = File(context.cacheDir, "not-there.wav").absolutePath
            controller.play(item, MediaKind.PODCAST, localPath = nothing, startPositionMs = PLACE_MS)
            val failed = withTimeoutOrNull(TIMEOUT_MS) {
                while (controller.player?.playerError == null) delay(PlaybackWaits.POLL_MS)
                true
            }
            assertNotNull("it did not fail. ${trail()}", failed)

            controller.seekTo(JUMP_MS)
            controller.seekBackward()
            val wanted = JUMP_MS - SeekSteps.BACK_MS
            assertEquals("the jump is not kept. ${trail()}", wanted, controller.jumps.of(item.id)?.toMs)
            assertEquals("the place that is shown. ${trail()}", wanted, controller.state.value?.positionMs)

            start(at = PLACE_MS)
            assertPlaysFrom(wanted)
        }
    }

    private fun start(at: Long) =
        controller.play(item, MediaKind.PODCAST, localPath = file.absolutePath, startPositionMs = at)

    private suspend fun assertStartsAt(positionMs: Long) {
        val line = "starts at ${positionMs}ms: jumped there during its start, which had taken the place ${PLACE_MS}ms"
        val said = withTimeoutOrNull(TIMEOUT_MS) {
            while (Breadcrumbs.snapshot().none { line in it.message }) delay(PlaybackWaits.POLL_MS)
            true
        }
        assertEquals("no line \"$line\". ${trail()}", true, said)
    }

    private suspend fun assertPlaysFrom(positionMs: Long) = assertNotNull(
        "it does not play from ${positionMs}ms. ${trail()}",
        PlaybackWaits.awaitStateOf(controller, item.id, TIMEOUT_MS) { it.isPlaying && it.positionMs >= positionMs },
    )

    private fun trail() = "state=${controller.state.value} trail=" +
        Breadcrumbs.snapshot().takeLast(TRAIL).map { it.message }

    private companion object {
        const val TIMEOUT_MS = 20_000L
        const val SETTLE_MS = 1_000L
        const val SECONDS = 120
        const val PLACE_MS = 20_000L
        const val SAVED_MS = 60_000L
        const val JUMP_MS = 90_000L
        const val TRAIL = 25
    }
}
