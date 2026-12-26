package com.dewijones92.totum.playback

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSessionService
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
import com.dewijones92.totum.support.SilentWav
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

@OptIn(UnstableApi::class)
class APausedServiceStaysInTheForegroundTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as TotumApplication
    private val controller get() = app.container.playbackController

    @After
    fun media3sOwnLimitAgain() = media3LeavesAfter(MEDIA3S_LIMIT_MS)

    @Test
    fun aPausePastMedia3sOwnLimitKeepsTheServiceInTheForegroundUntilPlaybackIsStopped() {
        playsSteadily()
        assertTrue("a playing service is in the foreground", inForeground())
        media3LeavesAfter(SHORT_LIMIT_MS)
        Breadcrumbs.clear()

        instrumentation.runOnMainSync { controller.setPlaying(false) }
        waitFor("media3's limit to pass") { logged("keeping the service in the foreground while paused") }
        Thread.sleep(SETTLE_MS)

        assertTrue("media3 took the paused service out of the foreground", inForeground())

        instrumentation.runOnMainSync { controller.player?.stop() }

        waitFor("the stopped service to leave the foreground") { !inForeground() }
    }

    @Test
    fun aStopAlsoTakesBackTheWishToPlaySoNoRescueStartsItAgain() {
        playsSteadily()

        instrumentation.runOnMainSync { controller.player?.stop() }

        waitFor("the stop to be kept as a pause") { controller.state.value?.wantsToPlay == false }
    }

    @Test
    fun aRefusedForegroundStartThatMedia3KeepsToItselfIsInTheLog() {
        playsSteadily()
        Breadcrumbs.clear()
        val told = MediaSessionService::class.java.getDeclaredMethod("onForegroundServiceStartNotAllowedException")
            .apply { isAccessible = true }

        instrumentation.runOnMainSync { told.invoke(service()) }

        waitFor("the refusal to be logged") { logged("refused to start the playback service in the foreground") }
        assertTrue("it plays on", controller.state.value?.isPlaying == true)
    }

    private fun playsSteadily() {
        waitFor("the phone's own controller") { controller.player != null }
        val file = File(app.cacheDir, "paused-in-the-foreground.wav").apply { writeBytes(SilentWav.bytes(LENGTH_S)) }
        val item = MediaItem(
            MediaItemId("paused-in-the-foreground"),
            SourceId("test"),
            "Paused for a long time",
            publishedAt = null,
            duration = null,
        )
        instrumentation.runOnMainSync {
            controller.play(item, kind = MediaKind.PODCAST, localPath = file.absolutePath)
        }
        waitFor("it to play steadily") {
            controller.state.value?.let { it.itemId == item.id && it.isPlaying && it.positionMs >= STEADY_MS } == true
        }
    }

    private fun service(): PlaybackService {
        val threads = Class.forName("android.app.ActivityThread")
        val thread = threads.getMethod("currentActivityThread").invoke(null)
        val services = threads.getDeclaredField("mServices").apply { isAccessible = true }.get(thread) as Map<*, *>
        return services.values.filterIsInstance<PlaybackService>().single()
    }

    private fun media3LeavesAfter(ms: Long) =
        instrumentation.runOnMainSync { service().setForegroundServiceTimeoutMs(ms) }

    private fun inForeground(): Boolean {
        var type = 0
        instrumentation.runOnMainSync { type = service().foregroundServiceType }
        return type != 0
    }

    private fun logged(fragment: String) = Breadcrumbs.snapshot().any { fragment in it.message }

    private fun waitFor(what: String, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!check() && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        assertTrue("timed out waiting for $what", check())
    }

    private companion object {
        const val WAIT_MS = 15_000L
        const val POLL_MS = 100L
        const val STEADY_MS = 1_000L
        const val SETTLE_MS = 1_000L
        const val SHORT_LIMIT_MS = 1_000L
        const val MEDIA3S_LIMIT_MS = 600_000L
        const val LENGTH_S = 90
    }
}
