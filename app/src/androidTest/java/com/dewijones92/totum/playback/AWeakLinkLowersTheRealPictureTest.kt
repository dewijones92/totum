package com.dewijones92.totum.playback

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PlaybackWaits
import com.dewijones92.totum.support.VideoInTwoHeights
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.QueueNoticeToasts
import com.dewijones92.totum.ui.common.VideoSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AWeakLinkLowersTheRealPictureTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(ComponentActivity::class.java)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container get() = (context.applicationContext as TotumApplication).container
    private val controller get() = container.playbackController
    private val queue get() = container.playbackQueue
    private val video by lazy { VideoInTwoHeights("two-heights-${System.nanoTime()}") }

    @Before
    fun showThePicture() = runBlocking {
        assertNotNull("the controller never connected", awaitOrNull(START_MS) { onMain { controller.player } })
        with(container.appPreferences) {
            setPlaybackMode(PlaybackMode.VIDEO)
            setWifiMaxHeight(VideoInTwoHeights.HIGH)
            setCellularMaxHeight(VideoInTwoHeights.HIGH)
            setAutoDownloadQueue(false)
        }
        onMain {
            controller.setSkipSilence(false)
            queue.clear()
        }
        activity.scenario.onActivity {
            it.setContent {
                controller.player?.let { player -> VideoSurface(player, Modifier.fillMaxSize()) }
                QueueNoticeToasts(queue)
            }
        }
        Breadcrumbs.clear()
    }

    @After
    fun tearDown() = runBlocking {
        onMain { queue.clear() }
        video.close()
    }

    @Test
    fun aHeightTheLinkCannotCarryBecomesTheOneBelowAndThePictureMovesOn() = runBlocking {
        startTheHighPicture()

        val lowered = awaitOrNull(RESCUES_MS) { placeItWasLoweredAt() }
        assertNotNull("the last rescue never went one height lower. ${whatHappened()}", lowered)
        val place = requireNotNull(lowered)
        assertTrue("the first rescue is the same height again. ${whatHappened()}", said("stall replay=true") == 1)
        assertTrue("it has to be stuck after some of the picture: $place", place > PLAYED_FIRST_MS)

        val low = awaitOrNull(START_MS) { playingAt(VideoInTwoHeights.LOW) }
        assertNotNull("the lower picture never played. ${whatHappened()}", low)
        assertTrue("it went on at $low, not at $place", requireNotNull(low) in place - NEAR_MS..place + NEAR_MS)
        TestShots.take("a-weak-link-lowered-the-picture")

        val movedOn = awaitOrNull(START_MS) { playingAt(VideoInTwoHeights.LOW)?.takeIf { it > place + MOVED_ON_MS } }
        assertNotNull("the lower picture did not move on from $place. ${whatHappened()}", movedOn)
        assertEquals("the message on the screen. ${whatHappened()}", 1, said(message()))
        assertTrue("too few pictures were drawn", framesDrawnSinceItWasLowered() > FRAMES_OF_A_MOVING_PICTURE)
    }

    @Test
    fun stopDuringTheRescueStaysStopped() = runBlocking {
        startTheHighPicture()
        val rescues = awaitOrNull(RESCUES_MS) { said("(rescue 1 of 2)").takeIf { it > 0 } }
        assertNotNull("no rescue began. ${whatHappened()}", rescues)

        onMain { controller.player?.stop() }
        delay(LONGER_THAN_THE_NEXT_RESCUE_MS)

        val state = controller.state.value
        assertTrue("it plays again: $state", state?.isPlaying != true && state?.wantsToPlay != true)
        assertEquals("nothing is lowered after a stop. ${whatHappened()}", null, placeItWasLoweredAt())
        assertEquals("and nothing is said. ${whatHappened()}", 0, said(message()))
    }

    private suspend fun startTheHighPicture() {
        onMain { queue.playNow(video.item) }
        val high = awaitOrNull(START_MS) { playingAt(VideoInTwoHeights.HIGH) }
        assertNotNull("the high picture never played. ${whatHappened()}", high)
    }

    private suspend fun playingAt(height: Int): Long? = onMain {
        controller.state.value
            ?.takeIf { it.isPlaying && it.itemId == video.item.item.id }
            ?.takeIf { controller.player?.videoSize?.height == height }
            ?.positionMs
    }

    private fun placeItWasLoweredAt(): Long? =
        trail().firstNotNullOfOrNull { LOWERED.find(it) }?.groupValues?.get(1)?.toLong()

    private suspend fun framesDrawnSinceItWasLowered(): Int {
        Vitals.set(LAST_FRAMES, "")
        onMain { controller.player?.stop() }
        val counted = awaitOrNull(START_MS) { RENDERED.find(Vitals.snapshot()[LAST_FRAMES].orEmpty()) }
        return requireNotNull(counted) { "the player never said how many it drew. ${whatHappened()}" }
            .groupValues[1].toInt()
    }

    private fun message() =
        "toast: " + context.getString(R.string.notice_picture_lowered_for_the_link, "${VideoInTwoHeights.LOW}p")

    private fun trail() = Breadcrumbs.snapshot().map { it.message }

    private fun said(text: String) = trail().count { text in it }

    private fun whatHappened() = "state=${controller.state.value} trail=${trail().takeLast(LINES_SHOWN)}"

    private suspend fun <T> onMain(act: suspend () -> T): T = withContext(Dispatchers.Main) { act() }

    private suspend fun <T : Any> awaitOrNull(timeoutMs: Long, look: suspend () -> T?): T? =
        withTimeoutOrNull(timeoutMs) {
            var found = look()
            while (found == null) {
                delay(PlaybackWaits.POLL_MS)
                found = look()
            }
            found
        }

    private companion object {
        val LOWERED = Regex("""stepped two-heights-\d+ down to 360p, keeping the place at (\d+)ms""")
        val RENDERED = Regex("""rendered=(\d+)""")
        const val LAST_FRAMES = "playback.lastVideoFrames"
        const val START_MS = 60_000L
        const val RESCUES_MS = 120_000L
        const val LONGER_THAN_THE_NEXT_RESCUE_MS = 35_000L
        const val PLAYED_FIRST_MS = 3_000L
        const val NEAR_MS = 3_000L
        const val MOVED_ON_MS = 6_000L
        const val FRAMES_OF_A_MOVING_PICTURE = 30
        const val LINES_SHOWN = 40
    }
}
