package com.dewijones92.totum.video

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.cast.control.FakeRenderer
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.eventually
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * The name of the TV comes from the real service here. A browser page is told in the same place, and
 * `ADeviceThatGoesAwayPausesHereTest` reads its name. The addresses lead nowhere: only what is offered counts.
 */
class AQualityPickedWhileATvPlaysIsForThatTvTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val container = (instrumentation.targetContext.applicationContext as TotumApplication).container
    private val controller = container.playbackController
    private val tv = FakeRenderer("http-get:*:video/mp4:*")
    private val choices = StreamChoices()
    private val launcher = VideoPlaybackLauncher(
        VideoResolver(ThreeHeights(), SkipSegmentSource { emptyList() }),
        controller,
        FakeYouTubeWatchHistory(),
        InMemoryPlayHistoryStore(),
        choices = choices,
    )

    @Before
    fun thePlayerIsThere() = eventually("the player is there", SLOW_MS) { controller.player != null }

    @After
    fun letGo() {
        controller.disconnectNearby()
        eventually("the TV is let go", SLOW_MS) { controller.nearbyConnection.value == null }
        instrumentation.runOnMainSync {
            controller.player?.stop()
            controller.player?.clearMediaItems()
        }
        tv.close()
    }

    @Test
    fun itLimitsWhatTheTvIsOfferedAndLeavesTheChoiceOfThisPhoneAlone() {
        controller.connectNearby(
            DiscoveredDevice(
                id = "uuid:a-test-tv",
                name = TV,
                host = "127.0.0.1",
                port = tv.port,
                protocol = DiscoveredProtocol.DLNA,
                descriptionUrl = tv.descriptionUrl,
            ),
        )
        eventually("the player knows which TV it is", SLOW_MS) { controller.castDevice.value == TV }
        runBlocking(Dispatchers.Main) { launcher.play(listing(), WATCH) }
        eventually("the TV is offered them all", SLOW_MS) { offered() == listOf(360, 720, 1080) }
        val onThePhone = launcher.quality.value.selectedId

        instrumentation.runOnMainSync {
            launcher.selectQuality(launcher.quality.value.options.first { it.height == 720 }.id)
        }

        eventually("the TV is offered what is within the pick", SLOW_MS) { offered() == listOf(360, 720) }
        assertEquals(720, launcher.atMostThere())
        assertNull("the height for this phone", choices.height)
        assertEquals(onThePhone, launcher.quality.value.selectedId)
    }

    private fun offered(): List<Int> {
        var lines = emptyList<String>()
        instrumentation.runOnMainSync {
            lines = controller.player?.currentMediaItem?.requestMetadata?.extras
                ?.getStringArrayList("com.dewijones92.totum.VIDEO_LADDER").orEmpty()
        }
        return HEIGHTS.filter { height -> lines.any { "/h$height" in it } }
    }

    private class ThreeHeights : YtDlpEngine by FakeYtDlpEngine() {
        override suspend fun extract(url: HttpUrl): ExtractionResult = ExtractionResult.Success(
            MediaMetadata(
                id = ID,
                title = TITLE,
                uploader = null,
                durationSeconds = 600,
                thumbnailUrl = null,
                formats = HEIGHTS.map(::picture) + SOUND,
            ),
        )

        private fun picture(height: Int) = MediaFormat(
            "$height", "mp4", height * 16 / 9, height, true, false, 1_000L * height,
            "$NOWHERE/h$height", "avc1.640028", null,
        )
    }

    private fun listing() = MediaItem(
        id = MediaItemId(ID),
        sourceId = SourceId("youtube"),
        title = TITLE,
        publishedAt = null,
        duration = null,
        mediaUrl = WATCH,
    )

    private companion object {
        const val TV = "A test TV"
        const val ID = "a-pick-for-a-tv"
        const val TITLE = "A pick for a TV"
        const val NOWHERE = "http://127.0.0.1:9"
        const val SLOW_MS = 30_000L
        val WATCH = HttpUrl.of("https://www.youtube.com/watch?v=$ID")
        val HEIGHTS = listOf(360, 720, 1080)
        val SOUND = MediaFormat(
            "140", "m4a", null, null, false, true, 500_000,
            "$NOWHERE/audio", null, "mp4a.40.2",
        )
    }
}
