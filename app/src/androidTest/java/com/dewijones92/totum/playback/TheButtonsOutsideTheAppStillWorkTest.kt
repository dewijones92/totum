package com.dewijones92.totum.playback

import android.app.Notification
import android.app.NotificationManager
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

class TheButtonsOutsideTheAppStillWorkTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val activity = ActivityScenarioRule(MainActivity::class.java)

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val app = context.applicationContext as TotumApplication
    private val controller get() = app.container.playbackController
    private val names = listOf(
        R.string.playback_queue_previous,
        R.string.playback_queue_next,
        R.string.playback_item_save_moment,
        R.string.playback_item_download,
    ).map { context.getString(it) }

    @Before
    fun playSomething() {
        waitFor("the app's controller to connect") { controller.player != null }
        val file = File(context.cacheDir, "outside-buttons.wav").apply { writeBytes(SilentWav.bytes(90)) }
        val item = MediaItem(
            MediaItemId("outside-buttons"),
            SourceId("test"),
            "Outside buttons",
            publishedAt = null,
            duration = null,
        )
        instrumentation.runOnMainSync {
            app.container.playbackQueue.clear()
            controller.play(
                item,
                kind = MediaKind.PODCAST,
                localPath = file.absolutePath,
                skipSegments = emptyList(),
                subtitles = emptyList(),
            )
        }
        waitFor("it to play") { controller.state.value?.let { it.itemId == item.id && it.isPlaying } == true }
        waitFor("the notification with its buttons") {
            shown()?.actions.orEmpty().map { "${it.title}" }.containsAll(names)
        }
        Breadcrumbs.clear()
    }

    @After
    fun stop() = instrumentation.runOnMainSync {
        controller.player?.stop()
        controller.player?.clearMediaItems()
    }

    private fun shown(): Notification? = context.getSystemService(NotificationManager::class.java)
        .activeNotifications
        .firstOrNull { it.id == PHONE_NOTIFICATION_ID }
        ?.notification

    private fun waitFor(what: String, check: () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!check() && System.currentTimeMillis() < deadline) Thread.sleep(POLL_MS)
        assertTrue("timed out waiting for $what", check())
    }

    private fun logged(fragment: String) = Breadcrumbs.snapshot().any { fragment in it.message }

    private fun waitForTheAppToBeTold() {
        waitFor("the service to take the press") { logged("queue PREVIOUS from the notification") }
        waitFor("the app to act on it") { logged("PREVIOUS from a media key or the notification") }
    }

    private fun platformController(): MediaController {
        val token = checkNotNull(shown()).extras
            .getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
        return MediaController(context, checkNotNull(token))
    }

    @Test
    fun aButtonPressedInTheNotificationReachesTheApp() {
        val previous = checkNotNull(shown()).actions.first { "${it.title}" == names.first() }

        previous.actionIntent.send()

        waitForTheAppToBeTold()
    }

    @Test
    fun theLockScreenIsGivenEveryButtonAndAPressReachesTheApp() {
        val platform = platformController()
        val offered = platform.playbackState?.customActions.orEmpty()

        assertEquals(names, offered.map { "${it.name}" }.filter { it in names })
        platform.transportControls.sendCustomAction(offered.first { "${it.name}" == names.first() }, null)

        waitForTheAppToBeTold()
    }

    @Test
    fun thePlatformSessionOffersPlayAndSpeedAndHoldsNothingOfTheCastStatus() {
        val platform = platformController()
        val actions = checkNotNull(platform.playbackState).actions

        assertEquals(SHOWN, actions and SHOWN)
        assertEquals(0L, actions and CHOOSES_ITEMS)
        assertEquals(emptyList<String>(), platform.extras?.keySet().orEmpty().filter { it in CAST_STATUS })
    }

    private companion object {
        const val WAIT_MS = 15_000L
        const val POLL_MS = 100L
        const val PHONE_NOTIFICATION_ID = 1001
        const val SHOWN = PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SET_PLAYBACK_SPEED
        const val CHOOSES_ITEMS = PlaybackState.ACTION_PLAY_FROM_URI or
            PlaybackState.ACTION_PLAY_FROM_SEARCH or
            PlaybackState.ACTION_PLAY_FROM_MEDIA_ID
        val CAST_STATUS = setOf("screens", "screen_page", "cast_device", "nearby_device", "picture_parked")
    }
}
