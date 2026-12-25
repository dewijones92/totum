package com.dewijones92.totum.playback

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.support.DeviceRadios.goOntoWifi
import com.dewijones92.totum.support.DeviceRadios.haveMobileDataReady
import com.dewijones92.totum.support.DeviceRadios.shell
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PlaybackWaits
import com.dewijones92.totum.support.RangedMediaServer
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
import java.io.File

/**
 * The Wi-Fi-drops-mid-video switch, with real radios and a real player.
 *
 * Dewi, 2026-08-04: *"if the phone is playing video but then there is suddenly no wifi, a
 * notification appears saying 'hey we have switched to listening only mode'"*.
 *
 * The decision is covered by ten unit tests; what they cannot reach is everything around it — that
 * the player actually reports `hasVideo`, that turning Wi-Fi off really does leave a METERED
 * connection rather than no connection, and that the re-prepare survives. The emulator carries both
 * a mobile and a Wi-Fi network, so `svc wifi disable` falls back to mobile exactly as a phone does
 * when you walk out of the house — which is the scenario, not an approximation of it.
 *
 * The clip is STREAMED, from a server inside this test, because a clip playing from a file on the phone
 * keeps its picture (report 20261224T094124) and has its own case here.
 *
 * **What this deliberately does NOT prove:** that less data is used. The server is on the device, so
 * nothing crosses the mobile network either way. The saving was measured separately and is not in doubt (15.2
 * MB/min against 2.1); what was unproven is the machinery, and that is what runs here.
 *
 * The clip is a 90-second black 320x240 H.264 with silent audio, ~69KB, generated with ffmpeg
 * rather than sourced — the repository carries no real media, and it only has to have a video track
 * for the player to report one.
 */
class MeteredAudioSwitchDeviceTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    /** Foreground, or the platform refuses audio focus and nothing ever plays. */
    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app = context.applicationContext as TotumApplication
    private val container get() = app.container
    private val controller get() = container.playbackController
    private val queue get() = container.playbackQueue

    private lateinit var clip: File
    private lateinit var server: RangedMediaServer

    @Before
    fun setUp() {
        clip = File(context.cacheDir, "clip.mp4")
        instrumentation.context.assets.open("clip.mp4").use { input ->
            clip.outputStream().use(input::copyTo)
        }
        server = RangedMediaServer(clip.readBytes(), contentType = "video/mp4")
        goOntoWifi()
        // Before the wait below, or a "re-armed" left by an earlier test ends it at once.
        Breadcrumbs.clear()
        runBlocking(Dispatchers.Main) {
            awaitControllerConnected()
            // Video mode, or there is no video to drop and the whole test is vacuous.
            container.appPreferences.setPlaybackMode(PlaybackMode.VIDEO)
            container.appPreferences.setAutoDownloadQueue(false)
            queue.clear()
            controller.player?.stop()
            controller.player?.clearMediaItems()
            awaitRearmed()
        }
        Breadcrumbs.clear()
    }

    /**
     * Waits until the switch has certainly forgotten the last stretch of mobile data.
     *
     * `MeteredAudioSwitch` samples every 5s and only ends a stretch on a tick that SEES an
     * unmetered network — so the previous test, which deliberately stays past the 15-second hold,
     * leaves the stretch running until such a tick lands. Without this, `a momentary drop onto
     * mobile data changes nothing` puts its 6-second blip on top of 15 seconds already banked, the
     * switch fires immediately, and the test fails having proved nothing about hysteresis. It passed
     * in isolation and failed after its sibling, on 2026-08-17.
     *
     * Both exits establish the precondition: either the re-arm breadcrumb arrives, or a full
     * sampling interval has passed with the network unmetered, which zeroes it by definition. The
     * breadcrumb only appears when there WAS accumulation, so waiting for it unconditionally would
     * hang whenever this test class runs on its own. Both need the phone to be on Wi-Fi already, which
     * [goOntoWifi] has made sure of: on mobile data the wait ran out and the test failed (2026-12-24).
     */
    private suspend fun awaitRearmed() {
        awaitTrail(REARMED, ONE_LOOK_MS)
    }

    @After
    fun tearDown() {
        // FIRST and unconditionally: a device left on mobile-only would change the meaning of every
        // test that runs after this one.
        try {
            goOntoWifi()
        } finally {
            runBlocking(Dispatchers.Main) {
                queue.clear()
                controller.player?.stop()
                controller.player?.clearMediaItems()
                container.appPreferences.setPlaybackMode(PlaybackMode.AUTO)
            }
            server.close()
            clip.delete()
        }
    }

    @Test
    fun `dropping onto mobile data while a video plays switches it to audio`() =
        runBlocking(Dispatchers.Main) {
            withContext(Dispatchers.IO) { haveMobileDataReady() }
            queue.playNow(streamedClip())
            assertTrue("the clip never started playing with video", awaitPlayingVideo())

            // Off Wi-Fi, onto mobile — the emulator keeps a cellular network up, so this is a
            // change of network rather than a loss of one.
            shell("svc wifi disable")

            val switched = awaitTrail("switching to audio only")

            assertTrue(
                "walking onto mobile data with a video playing must switch to audio. Trail: " +
                    Breadcrumbs.snapshot().map { it.message }.filter { "data" in it || "metered" in it },
                switched,
            )
            assertEquals(
                "the switch must flip the real listen mode, so the player's own toggle is the undo",
                PlaybackMode.AUDIO,
                container.appPreferences.settings.value.playbackMode,
            )
            val soundOnly = PlaybackWaits.awaitStateOf(controller, MediaItemId(CLIP_ID), START_TIMEOUT_MS) {
                it.isPlaying && !it.hasVideo
            }
            assertTrue(
                "after the switch the clip must go on playing with no picture. State: ${controller.state.value}",
                soundOnly != null,
            )
        }

    /**
     * And it holds off first. This is the case that decides whether the feature is tolerable: a
     * lift or a tunnel must not re-prepare the player, and a phone that flaps would otherwise
     * stutter continuously.
     *
     * The app has to notice the drop, or this proves nothing. It cannot rightly miss it: the phone is off Wi-Fi for
     * longer than the 5 s between two looks (about 10 s in nine CI runs, because Wi-Fi needs 4 s to come back). Its
     * "re-armed" line says that it saw mobile data and then its end. After that comes one more look, for a late switch.
     */
    @Test
    fun `a momentary drop onto mobile data changes nothing`() = runBlocking(Dispatchers.Main) {
        queue.playNow(streamedClip())
        assertTrue("the clip never started playing with video", awaitPlayingVideo())

        shell("svc wifi disable")
        delay(BLIP_MS)
        shell("svc wifi enable")
        val noticed = awaitTrail(REARMED, SETTLE_MS)
        delay(ONE_LOOK_MS)

        assertTrue(
            "the app never noticed the drop and its end, so this proves nothing about a drop. Trail: " +
                Breadcrumbs.snapshot().map { it.message }.filter { "data" in it || "metered" in it },
            noticed,
        )
        assertEquals(
            "a brief blip must leave the mode alone",
            PlaybackMode.VIDEO,
            container.appPreferences.settings.value.playbackMode,
        )
    }

    /** The wait is for the switch's own words, so passing means it looked at the clip and left it alone. */
    @Test
    fun `a video playing from a file on the phone keeps its picture on mobile data`() = runBlocking(Dispatchers.Main) {
        queue.playNow(downloadedClip())
        assertTrue("the clip never started playing with video", awaitPlayingVideo())

        shell("svc wifi disable")

        assertTrue(
            "the switch never considered the clip on mobile data. Trail: " +
                Breadcrumbs.snapshot().map { it.message }.filter { "data" in it || "metered" in it },
            awaitTrail("not switching, it plays from a file on this phone"),
        )
        assertEquals(
            "a file on the phone costs no data, so its picture stays",
            PlaybackMode.VIDEO,
            container.appPreferences.settings.value.playbackMode,
        )
    }

    private suspend fun awaitTrail(words: String, withinMs: Long = SWITCH_TIMEOUT_MS): Boolean =
        withTimeoutOrNull(withinMs) {
            while (Breadcrumbs.snapshot().none { words in it.message }) delay(POLL_MS)
            true
        } ?: false

    private fun streamedClip() =
        clipPlayedBy(PlayHandle.Podcast(), mediaUrl = HttpUrl.of(server.url("/clip.mp4")))

    private fun downloadedClip() = clipPlayedBy(PlayHandle.Podcast(clip.absolutePath), mediaUrl = null)

    private fun clipPlayedBy(handle: PlayHandle, mediaUrl: HttpUrl?) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(CLIP_ID),
            sourceId = SourceId("test"),
            title = "a clip with a picture",
            publishedAt = null,
            duration = null,
            mediaUrl = mediaUrl,
        ),
        handle = handle,
    )

    private suspend fun awaitPlayingVideo(): Boolean =
        PlaybackWaits.awaitStateOf(controller, MediaItemId(CLIP_ID), START_TIMEOUT_MS) {
            it.isPlaying && it.hasVideo
        } != null

    private suspend fun awaitControllerConnected() {
        val connected = withTimeoutOrNull(START_TIMEOUT_MS) {
            while (controller.player == null) delay(POLL_MS)
            true
        }
        assertEquals("the media controller never connected to the playback service", true, connected)
    }

    private companion object {
        const val CLIP_ID = "a-clip"
        const val START_TIMEOUT_MS = 30_000L

        /** Must outlast the 15-second hold plus two 5-second sampling intervals. */
        const val SWITCH_TIMEOUT_MS = 45_000L

        /** Under the hold with the 4 s or so Wi-Fi needs to come back, so it is a blip by definition. */
        const val BLIP_MS = 6_000L

        /** What the app logs at the first look that finds Wi-Fi again after one that found mobile data. */
        const val REARMED = "the switch is re-armed"

        /** One 5-second sampling interval plus margin: the app has looked at least once more after this. */
        const val ONE_LOOK_MS = 7_000L

        /** Wi-Fi's 4 s or so to come back and the next look, with room: it took 4.5 to 9.5 s in nine CI runs. */
        const val SETTLE_MS = 25_000L
        const val POLL_MS = 250L
    }
}
