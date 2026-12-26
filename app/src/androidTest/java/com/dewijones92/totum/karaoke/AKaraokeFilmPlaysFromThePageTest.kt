package com.dewijones92.totum.karaoke

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.MadeUpKaraokePage
import com.dewijones92.totum.support.PlaybackWaits
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.karaoke.KARAOKE_SONGS_TAG
import com.dewijones92.totum.ui.karaoke.KARAOKE_TILE_TAG
import com.dewijones92.totum.ui.library.LIBRARY_LIST_TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream

/** The real app, player and lookup, from the tile in the Library, against a made-up page on this device. */
class AKaraokeFilmPlaysFromThePageTest {

    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val container = (instrumentation.targetContext.applicationContext as TotumApplication).container
    private val controller get() = container.playbackController
    private lateinit var page: MadeUpKaraokePage
    private lateinit var before: KaraokeSettings

    @Before
    fun aPageIsSetAndTheQueueIsEmpty() {
        page = MadeUpKaraokePage(
            film = instrumentation.context.assets.open("clip.mp4").use { it.readBytes() },
            picture = aPicture(),
        )
        before = container.karaoke.settings.value
        compose.waitUntil(STARTS_MS) { controller.player != null }
        compose.runOnUiThread {
            controller.player?.stop()
            controller.player?.clearMediaItems()
            container.appPreferences.setPlaybackMode(PlaybackMode.AUDIO)
            container.karaoke.setAddress(page.address)
            container.karaoke.setSinger(Singer.ON)
        }
        runBlocking(Dispatchers.Main) { container.playbackQueue.clear() }
    }

    @After
    fun tearDown() {
        compose.runOnUiThread {
            controller.player?.stop()
            controller.player?.clearMediaItems()
            container.karaoke.setAddress(before.address)
            container.karaoke.setSinger(before.singer)
        }
        page.close()
    }

    @Test
    fun aTapPlaysTheFilmAndTheSingerIsSwitchedOffAtItsPlace() {
        compose.runOnUiThread {
            compose.activity.setContent { TotumTheme { AppShell(container, askForNotifications = {}) } }
        }
        compose.onNodeWithText(text(R.string.destination_library)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(LIBRARY_LIST_TAG).performScrollToNode(hasTestTag(KARAOKE_TILE_TAG))
        TestShots.take("karaoke-tile")
        compose.onNodeWithTag(KARAOKE_TILE_TAG).performClick()
        val row = hasText(MadeUpKaraokePage.TITLE) and hasAnyAncestor(hasTestTag(KARAOKE_SONGS_TAG))
        compose.waitUntil(STARTS_MS) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        TestShots.take("karaoke-songs", withoutToasts = true)

        compose.onAllNodes(row).onFirst().performClick()

        val playing = await("the film with the singer did not play") { it.hasVideo && it.positionMs > FAR_ENOUGH_MS }
        assertEquals(page.host + MadeUpKaraokePage.WITH_SINGER, source())
        TestShots.take("karaoke-plays", withoutToasts = true)

        container.karaoke.setSinger(Singer.OFF)
        val switched = runBlocking(Dispatchers.Main) { container.playbackQueue.switchCurrentMode(SONG) }
        assertTrue("the singer could not be switched off", switched)
        val after = await("the film without the singer did not play") { it.isPlaying && it.hasVideo }
        assertEquals(page.host + MadeUpKaraokePage.WITHOUT_SINGER, source())
        assertTrue(
            "it went back from ${playing.positionMs}ms to ${after.positionMs}ms",
            after.positionMs >= playing.positionMs - KEEPS_ITS_PLACE_MS,
        )
        val kept = runBlocking { container.playHistoryStore.observe().first() }.first { it.item.id == SONG }
        val queued = container.playbackQueue.state.value.entries.map { it.item }
        assertEquals("one song is one entry", listOf(SONG), queued.map { it.item.id })
        assertFalse("an address was kept: $kept $queued", page.host in "$kept $queued")
    }

    private fun await(missing: String, until: (PlaybackState) -> Boolean): PlaybackState {
        val state = runBlocking { PlaybackWaits.awaitStateOf(controller, SONG, STARTS_MS, until) }
        assertNotNull("$missing; ${PlaybackWaits.whatIsActuallyPlaying(controller)}", state)
        return requireNotNull(state)
    }

    private fun source(): String? =
        compose.runOnUiThread { controller.player?.currentMediaItem?.localConfiguration?.uri?.toString() }

    private val MadeUpKaraokePage.host get() = address.removeSuffix("/sing")

    private fun text(id: Int) = instrumentation.targetContext.getString(id)

    private fun aPicture(): ByteArray = ByteArrayOutputStream().also { out ->
        val drawn = Bitmap.createBitmap(PICTURE_WIDTH, PICTURE_HEIGHT, Bitmap.Config.ARGB_8888)
        drawn.eraseColor(Color.MAGENTA)
        drawn.compress(Bitmap.CompressFormat.JPEG, PICTURE_QUALITY, out)
    }.toByteArray()

    private companion object {
        val SONG = MediaItemId("karaoke:tin-boat")
        const val STARTS_MS = 30_000L
        const val FAR_ENOUGH_MS = 3_000L
        const val KEEPS_ITS_PLACE_MS = 1_000L
        const val PICTURE_WIDTH = 320
        const val PICTURE_HEIGHT = 180
        const val PICTURE_QUALITY = 90
    }
}
