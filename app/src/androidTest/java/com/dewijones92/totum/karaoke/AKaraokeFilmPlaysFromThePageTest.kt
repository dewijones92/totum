package com.dewijones92.totum.karaoke

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.compose.setContent
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.media3.common.Player
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.karaokeSong
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.MadeUpKaraokePage
import com.dewijones92.totum.support.PlaybackWaits
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.AppShell
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.PLACEMENT_NOW_TAG
import com.dewijones92.totum.ui.karaoke.KARAOKE_SONGS_TAG
import com.dewijones92.totum.ui.library.LIBRARY_LIST_TAG
import com.dewijones92.totum.ui.library.partTag
import com.dewijones92.totum.ui.queue.GROUP_DOWNLOAD_YES_TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs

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
            container.karaoke.setVolumes(null)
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
            container.karaoke.setVolumes(before.volumes)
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
        compose.onNodeWithTag(LIBRARY_LIST_TAG).performScrollToNode(hasTestTag(partTag(TotumPart.KARAOKE)))
        shot("karaoke-tile", hasTestTag(partTag(TotumPart.KARAOKE)))
        compose.onNodeWithTag(partTag(TotumPart.KARAOKE)).performClick()
        val row = hasText(MadeUpKaraokePage.TITLE) and hasAnyAncestor(hasTestTag(KARAOKE_SONGS_TAG))
        compose.waitUntil(STARTS_MS) { compose.onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
        shot("karaoke-songs", row)

        compose.onAllNodes(row).onFirst().performClick()
        compose.waitUntil(STARTS_MS) { compose.onAllNodesWithTag(PLACEMENT_NOW_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(PLACEMENT_NOW_TAG).performClick()

        await("the film with the singer did not play") { it.hasVideo && it.positionMs > FAR_ENOUGH_MS }
        assertEquals(page.host + MadeUpKaraokePage.WITH_SINGER, source())
        compose.onNodeWithTag(GROUP_DOWNLOAD_YES_TAG).assertDoesNotExist()
        val bar = hasText(MadeUpKaraokePage.TITLE) and hasAnyAncestor(hasTestTag(KARAOKE_SONGS_TAG)).not()
        compose.onAllNodes(bar).onFirst().performClick()
        compose.waitForIdle()
        shot("karaoke-plays", hasText(MadeUpKaraokePage.TITLE))

        val left = position()
        container.karaoke.setSinger(Singer.OFF)
        val switched = runBlocking(Dispatchers.Main) { container.playbackQueue.switchCurrentMode(SONG) }
        assertTrue("the singer could not be switched off", switched)
        compose.waitUntil(STARTS_MS) { source() == page.host + MadeUpKaraokePage.WITHOUT_SINGER }
        val came = position()
        assertTrue("it went from ${left}ms to ${came}ms", came >= left - KEEPS_ITS_PLACE_MS)
        await("the film without the singer did not play on from ${came}ms") {
            it.isPlaying && it.hasVideo && it.positionMs > came + PLAYS_ON_MS
        }
        val kept = runBlocking { container.playHistoryStore.observe().first() }.first { it.item.id == SONG }
        val queued = container.playbackQueue.state.value.entries.map { it.item }
        assertEquals("one song is one entry", listOf(SONG), queued.map { it.item.id })
        assertFalse("an address was kept: $kept $queued", page.host in "$kept $queued")
    }

    @Test
    fun aLookAtTheVolumesBringsThePartsAndTheFilmGoesOnAtItsPlace() {
        compose.runOnUiThread {
            compose.activity.setContent { TotumTheme { AppShell(container, askForNotifications = {}) } }
        }
        val song = runBlocking { requireNotNull(container.karaoke.songs().orNull()).single().toPlayable() }
        runBlocking(Dispatchers.Main) { container.playbackQueue.playNow(song) }
        val before = await("the film did not play") { it.isPlaying && it.hasVideo && it.positionMs > FAR_ENOUGH_MS }
        assertFalse("nobody asked for the parts yet", container.songVolumes.playsParts(SONG))
        val restarts = CopyOnWriteArrayList<Pair<Long, Long>>()
        compose.runOnUiThread { requireNotNull(controller.player).addListener(noting(restarts)) }

        container.applicationScope.launch {
            container.songVolumes.lookAt(requireNotNull(song.item.karaokeSong), container.applicationScope)
        }

        compose.waitUntil(STARTS_MS) { container.songVolumes.playsParts(SONG) }
        val after = await("the film did not go on with its parts") {
            it.isPlaying && it.hasVideo && it.positionMs > before.positionMs + PLAYS_ON_MS
        }
        assertTrue("$before $after", after.positionMs < before.positionMs + STARTS_MS)
        assertEquals("times it was started again: $restarts", 1, restarts.size)
        val (left, came) = restarts.single()
        assertTrue("it went from ${left}ms to ${came}ms", abs(came - left) <= NEAR_ITS_PLACE_MS)
        assertEquals("a TV would get the page's file", page.host + MadeUpKaraokePage.WITH_SINGER, source())
        compose.runOnUiThread {
            container.songVolumes.set(TrackVolumes(voice = 0f, piano = 1f, guide = 0f))
            container.songVolumes.letGo(requireNotNull(song.item.karaokeSong), container.applicationScope)
        }
        await("a volume stopped the film") { it.isPlaying && it.positionMs > after.positionMs + PLAYS_ON_MS }
        assertEquals("the voice at 0 is no other file", page.host + MadeUpKaraokePage.WITH_SINGER, source())
    }

    private fun await(missing: String, until: (PlaybackState) -> Boolean): PlaybackState {
        val state = runBlocking { PlaybackWaits.awaitStateOf(controller, SONG, STARTS_MS, until) }
        assertNotNull("$missing; ${PlaybackWaits.whatIsActuallyPlaying(controller)}", state)
        return requireNotNull(state)
    }

    /** A slow emulator draws a page long after it is laid out, so the picture waits until [what] is really drawn. */
    private fun shot(name: String, what: SemanticsMatcher) {
        compose.onAllNodes(what).onFirst().captureToImage()
        TestShots.take(name, withoutToasts = true)
    }

    /**
     * From where to where the player went, each time that it did not simply play on. The app's own copy of the
     * player also tells of a place that stays the same, where the player itself logs nothing: that is no jump.
     */
    private fun noting(jumps: MutableList<Pair<Long, Long>>) = object : Player.Listener {
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (old.positionMs != new.positionMs) jumps += old.positionMs to new.positionMs
        }
    }

    private fun position(): Long = compose.runOnUiThread { requireNotNull(controller.player).currentPosition }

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

        /** The place that the app knows can be half a second old, and more on a slow emulator. */
        const val NEAR_ITS_PLACE_MS = 2_000L
        const val PLAYS_ON_MS = 500L
        const val PICTURE_WIDTH = 320
        const val PICTURE_HEIGHT = 180
        const val PICTURE_QUALITY = 90
    }
}
