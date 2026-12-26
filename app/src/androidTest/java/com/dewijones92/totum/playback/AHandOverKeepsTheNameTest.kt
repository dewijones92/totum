package com.dewijones92.totum.playback

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.support.DeviceRadios
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PlaybackWaits
import com.dewijones92.totum.support.RangedMediaServer
import com.dewijones92.totum.support.SilentWav
import com.dewijones92.totum.support.VideoInTwoHeights
import com.dewijones92.totum.support.aGreenPicture
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.VideoSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class AHandOverKeepsTheNameTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(ComponentActivity::class.java)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container = (context.applicationContext as TotumApplication).container
    private val controller get() = container.playbackController
    private val queue get() = container.playbackQueue

    @Before
    fun connect() = runBlocking<Unit> {
        assertTrue("the controller never connected", within(START_MS) { onMain { controller.player != null } })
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
            it.setContent { controller.player?.let { player -> VideoSurface(player, Modifier.fillMaxSize()) } }
        }
        Breadcrumbs.clear()
    }

    @After
    fun stop() = runBlocking<Unit> {
        onMain {
            queue.clear()
            controller.player?.stop()
            controller.player?.clearMediaItems()
        }
    }

    @Test
    fun aNextItemThatWasLoadedAheadKeepsItsNameItsMakerAndItsPicture() = runBlocking<Unit> {
        RangedMediaServer(SilentWav.bytes(SECONDS)).use { sound ->
            RangedMediaServer(aGreenPicture(), contentType = "image/png").use { artwork ->
                val item = MediaItem(
                    id = MediaItemId("loaded-ahead-${System.nanoTime()}"),
                    sourceId = SourceId("test"),
                    title = "What came next",
                    publishedAt = null,
                    duration = null,
                    author = "Its maker",
                    thumbnailUrl = HttpUrl.of(artwork.url("/picture.png", statesLength = false)),
                    mediaUrl = HttpUrl.of(sound.url()),
                )
                onMain { controller.preloadNext(item.id, requireNotNull(item.mediaUrl)) }
                assertTrue("it was never held. ${trail()}", within(START_MS) { said("holding the first") })
                assertTrue("the held file was never asked for", within(START_MS) { sound.asked.isNotEmpty() })
                delay(ITS_HEADER_IS_READ_MS)

                onMain { controller.play(item) }

                assertHandedOverWithItsName(item)
                val played = within(START_MS) { onMain { controller.player?.isPlaying == true } }
                assertTrue("it never played. ${trail()}", played)
                android.util.Log.i("dewidebug", "dewidebug asked of the server: ${sound.asked}")
                assertTrue(
                    "the bytes loaded ahead are the ones played. ${trail()}",
                    said("the player owns ${item.id.value}'s preloaded source now"),
                )
            }
        }
    }

    @Test
    fun aRescueKeepsTheNameTheMakerAndThePicture() = runBlocking<Unit> {
        VideoInTwoHeights("rescued-${System.nanoTime()}").use { video ->
            onMain { queue.playNow(video.item) }

            assertHandedOverWithItsName(video.item.item)
            assertTrue("it was a rescue. ${trail()}", said("(rescue 1 of 2)"))
            inTheShade { TestShots.take("the-notification-after-a-rescue") }
        }
    }

    private suspend fun assertHandedOverWithItsName(item: MediaItem) {
        val handedOver = within(RESCUE_MS) { said("playing ${item.id.value} from the source held") }
        assertTrue("no held source was handed over. ${trail()}", handedOver)
        val seen = mutableSetOf<Named>()
        repeat(LOOKS) {
            seen += onMain { shownBySession() }
            delay(PlaybackWaits.POLL_MS)
        }
        val wanted = Named(item.id.value, item.title, item.author, item.thumbnailUrl?.value)
        assertEquals("what the session said after the hand-over. ${trail()}", setOf(wanted), seen)
    }

    private fun shownBySession(): Named {
        val current = requireNotNull(controller.player?.currentMediaItem)
        val shown = current.mediaMetadata
        return Named(
            current.mediaId,
            shown.title?.toString(),
            shown.artist?.toString(),
            shown.artworkUri?.toString(),
        )
    }

    private data class Named(val id: String, val title: String?, val maker: String?, val picture: String?)

    private fun inTheShade(look: () -> Unit) {
        DeviceRadios.read("cmd statusbar expand-notifications")
        try {
            look()
        } finally {
            DeviceRadios.read("cmd statusbar collapse")
        }
    }

    private fun said(text: String) = Breadcrumbs.snapshot().any { text in it.message }

    private fun trail() = Breadcrumbs.snapshot().map { it.message }.takeLast(LINES_SHOWN)

    private suspend fun <T> onMain(act: suspend () -> T): T = withContext(Dispatchers.Main) { act() }

    private suspend fun within(timeoutMs: Long, so: suspend () -> Boolean): Boolean = withTimeoutOrNull(timeoutMs) {
        while (!so()) delay(PlaybackWaits.POLL_MS)
        true
    } ?: false

    private companion object {
        const val SECONDS = 60
        const val START_MS = 60_000L
        const val RESCUE_MS = 120_000L
        const val LOOKS = 20
        const val ITS_HEADER_IS_READ_MS = 2_000L
        const val LINES_SHOWN = 30
    }
}
