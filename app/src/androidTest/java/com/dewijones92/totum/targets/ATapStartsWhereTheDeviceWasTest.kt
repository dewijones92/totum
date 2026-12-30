package com.dewijones92.totum.targets

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.data.targets.Begun
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.Media3PlaybackController
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PlaybackWaits
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.time.Duration.Companion.seconds

class ATapStartsWhereTheDeviceWasTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val saved = InMemoryPlaybackProgressStore()

    @Test
    fun aPausedItemStillInThePlayerStartsAtTheDevicesPlaceWhenItIsTapped() = runBlocking(Dispatchers.Main) {
        val clip = File(context.cacheDir, "device-place-clip.mp4")
        instrumentation.context.assets.open("clip.mp4").use { input -> clip.outputStream().use(input::copyTo) }
        val work = CoroutineScope(Dispatchers.Main + SupervisorJob())
        lateinit var real: Media3PlaybackController
        val places = PlacesFromDevices(
            saved,
            inThePlayer = { real.state.value?.itemId?.value },
            playing = { real.state.value?.takeIf { it.wantsToPlay && !it.hasEnded }?.itemId?.value },
        )
        real = Media3PlaybackController(context, work, DevicePlacesProgressStore(saved) { places })
        try {
            withTimeout(TIMEOUT) { while (real.player == null) delay(100) }
            real.play(talk(), skipSegments = emptyList(), subtitles = emptyList(), localPath = clip.absolutePath)
            real.awaits("playing") { it.isPlaying }
            real.seekTo(PHONE_MS)
            real.awaits("at the phone's place") { it.positionMs >= PHONE_MS }
            real.setPlaying(false)
            real.awaits("paused") { !it.wantsToPlay }
            withTimeout(TIMEOUT) { while ((saved.resumePositionMs(ID) ?: 0) < PHONE_MS) delay(50) }

            places.arrived(answer())
            places.sent(places.asTheyStand(listOf(ID.value)) { Begun.TOLD })
            val heard = DevicePlace(1, ID.value, BAR, DEVICE_MS, LENGTH_MS, atMs = System.currentTimeMillis())
            places.arrived(answer(heard))
            assertTrue("it waits while it is loaded", (saved.resumePositionMs(ID) ?: 0) < DEVICE_MS)
            assertEquals(BAR, places.others.value[ID.value]?.device)

            real.play(talk(), skipSegments = emptyList(), subtitles = emptyList(), localPath = clip.absolutePath)

            real.awaits("playing from the device's place") { it.isPlaying && it.positionMs >= DEVICE_MS }
            val left = places.others.value[ID.value]
            assertEquals("the phone's own place is the other one", null, left?.device)
            assertTrue("$left", (left?.positionMs ?: 0) in PHONE_MS until DEVICE_MS)
        } finally {
            real.player?.stop()
            real.player?.clearMediaItems()
            real.player?.release()
            work.cancel()
            clip.delete()
        }
    }

    private suspend fun Media3PlaybackController.awaits(
        what: String,
        until: (PlaybackState) -> Boolean,
    ) {
        val seen = PlaybackWaits.awaitStateOf(this, ID, TIMEOUT, until)
        assertTrue("Expected $what, got ${state.value}", seen != null)
    }

    private fun answer(vararg held: DevicePlace) =
        DevicePlacesAnswer("e", held.size.toLong(), System.currentTimeMillis(), held.toList())

    private fun talk() = MediaItem(
        ID,
        SourceId("test:device-place"),
        "A talk",
        publishedAt = null,
        duration = 90.seconds,
    )

    private companion object {
        val ID = MediaItemId("test-device-place")
        const val BAR = "🔈 Bar"
        const val PHONE_MS = 10_000L
        const val DEVICE_MS = 40_000L
        const val LENGTH_MS = 90_000L
        const val TIMEOUT = 15000L
    }
}
