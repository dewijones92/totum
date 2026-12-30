package com.dewijones92.totum.exsurge

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.support.ActivityWatch
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.support.SilentWav
import com.dewijones92.totum.support.keepsScreenOn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ExsurgeTakeoverFlowTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val exsurge = (context as TotumApplication).container.exsurge
    private lateinit var before: ExsurgeSettings

    @Before
    fun summon() {
        before = exsurge.view.value.settings
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            exsurge.updateSettings("test") {
                it.copy(
                    enabled = true,
                    quietOffice = true,
                    takeoverOverApps = false,
                    destinationPackage = context.packageName,
                    destinationRoute = ""
                )
            }
            exsurge.dispatch(ExsurgeEvent.SummonNow, "test")
        }
    }

    @After
    fun restore() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            exsurge.updateSettings("test") { before.copy(enabled = false) }
            exsurge.updateSettings("test") { before }
        }
    }

    @Test
    fun goFromTheTakeoverStartsTheBreak() {
        assertTrue(exsurge.view.value.memory.state is ExsurgeState.Summoned)
        ActivityScenario.launch<TakeoverActivity>(TakeoverActivity.intent(context)).use {
            compose.onNodeWithTag("exsurge-go").performScrollTo().performClick()
            compose.waitUntil(5_000) { exsurge.view.value.memory.state !is ExsurgeState.Summoned }
        }
        val state = exsurge.view.value.memory.state
        assertTrue(
            "expected the break to have started, was ${state.label()}",
            state is ExsurgeState.Rising || state is ExsurgeState.OnBreak
        )
    }

    @Test
    fun aChosenBreakLengthIsRememberedAndFixedOnTheBreak() {
        ActivityScenario.launch<TakeoverActivity>(TakeoverActivity.intent(context)).use {
            compose.onNodeWithTag("exsurge-break").performScrollTo()
                .performSemanticsAction(SemanticsActions.SetProgress) { it(10f) }
            compose.waitUntil(5_000) { exsurge.view.value.settings.breakMinutes == 10 }
            compose.onNodeWithTag("exsurge-walk").performScrollTo().performClick()
            compose.waitUntil(5_000) { exsurge.view.value.memory.state !is ExsurgeState.Summoned }
        }
        val state = exsurge.view.value.memory.state
        val summons = (state as? ExsurgeState.Rising)?.summons ?: (state as? ExsurgeState.OnBreak)?.summons
        assertEquals("break length on ${state.label()}", 10, summons?.breakMinutes)
        assertEquals(10, exsurge.view.value.settings.breakMinutes)
    }

    @Test
    fun aChosenSnoozeLengthIsRememberedAndUsedByTheNextSnooze() {
        ActivityScenario.launch<TakeoverActivity>(TakeoverActivity.intent(context)).use {
            compose.onNodeWithTag("exsurge-snooze-length").performScrollTo()
                .performSemanticsAction(SemanticsActions.SetProgress) { it(15f) }
            compose.waitUntil(5_000) { exsurge.view.value.settings.snoozeMinutes == 15 }
            compose.onNodeWithTag("exsurge-snooze").performScrollTo().performClick()
            compose.waitUntil(5_000) { exsurge.view.value.memory.state is ExsurgeState.Snoozed }
        }
        val snoozed = exsurge.view.value.memory.state as ExsurgeState.Snoozed
        val seconds = java.time.Duration.between(exsurge.view.value.at, snoozed.until).seconds
        assertEquals(15L, Math.round(seconds / 60.0))
    }

    @Test
    fun restartTheClockFromTheTakeoverStartsAFreshSittingForTheUsualLength() {
        val usual = exsurge.view.value.settings.sittingMinutes
        ActivityScenario.launch<TakeoverActivity>(TakeoverActivity.intent(context)).use {
            compose.onNodeWithTag("exsurge-restart").performScrollTo().performClick()
            compose.onNodeWithTag("exsurge-restart-ok").performClick()
            compose.waitUntil(5_000) { exsurge.view.value.memory.state is ExsurgeState.Sitting }
        }
        val state = exsurge.view.value.memory.state as ExsurgeState.Sitting
        val length = state.length(exsurge.view.value.settings).toMinutes().toInt()
        assertEquals("a fresh sitting of the usual length", usual, length)
    }

    @Test
    fun justWalkFromTheTakeoverStartsTheBreakWithoutTheLanguageApp() {
        ActivityScenario.launch<TakeoverActivity>(TakeoverActivity.intent(context)).use {
            compose.onNodeWithTag("exsurge-walk").performScrollTo().performClick()
            compose.waitUntil(5_000) { exsurge.view.value.memory.state !is ExsurgeState.Summoned }
        }
        val state = exsurge.view.value.memory.state
        val summons = (state as? ExsurgeState.Rising)?.summons ?: (state as? ExsurgeState.OnBreak)?.summons
        assertTrue("expected a walk-only break, was ${state.label()}", summons?.practise == false)
    }

    @Test
    fun whileTheAppIsPinnedTheTakeoverOpensInsideIt() {
        val takeover = ActivityWatch(TakeoverActivity::class.java)
        val app = ActivityWatch(MainActivity::class.java)
        val ports = AndroidExsurgePorts(
            context,
            playback = { error("nothing plays here") },
            summoning = { exsurge.view.value.memory.state is ExsurgeState.Summoned },
        ) { error("nothing is interrupted") }
        listOf(takeover, app).forEach((context as Application)::registerActivityLifecycleCallbacks)
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                PhoneInHand.pin(app.task)
                ports.showTakeover(TakeoverRequest(summonsId = 1, call = 1, overOtherApps = false, snoozeMinutes = 5))
                assertTrue("the takeover was held back by the pin", PhoneInHand.eventually { takeover.inFront })
                assertEquals(app.task, takeover.task)
                val otherApp = ExsurgeSettings(destinationPackage = "com.android.settings")
                assertFalse("Android opens no other app while one is pinned", ports.openDestination(otherApp))
                PhoneInHand.leaveThePin()

                PhoneInHand.shell("input keyevent KEYCODE_HOME")
                assertTrue("the phone did not go Home", PhoneInHand.eventually { !takeover.inFront })
                context.startActivity(TakeoverActivity.intent(context))
                assertTrue("no second takeover, in its own task", PhoneInHand.eventually { takeover.created == 2 })
                ports.hideTakeover()
                assertTrue("a takeover was left behind", PhoneInHand.eventually { takeover.destroyed == 2 })
            }
        } finally {
            ports.hideTakeover()
            PhoneInHand.leaveThePin()
            listOf(takeover, app).forEach((context as Application)::unregisterActivityLifecycleCallbacks)
        }
    }

    @Test
    fun theTakeoverKeepsTheScreenAwake() {
        ActivityScenario.launch<TakeoverActivity>(TakeoverActivity.intent(context)).use { scenario ->
            compose.waitForIdle()
            scenario.onActivity { activity ->
                assertTrue("the takeover must not let the screen dim", activity.keepsScreenOn())
            }
        }
    }

    @Test
    fun continueTotumFromTheTakeoverStartsAWalkingBreak() {
        ActivityScenario.launch<TakeoverActivity>(TakeoverActivity.intent(context)).use {
            compose.onNodeWithTag("exsurge-continue").performScrollTo().performClick()
            compose.waitUntil(5_000) { exsurge.view.value.memory.state !is ExsurgeState.Summoned }
        }
        val state = exsurge.view.value.memory.state
        val summons = (state as? ExsurgeState.Rising)?.summons ?: (state as? ExsurgeState.OnBreak)?.summons
        assertTrue("expected a walking break, was ${state.label()}", summons?.practise == false)
    }

    @Test
    fun continueTotumResumesThePausedPodcastWithoutReplayingIt() = continueCurrent(MediaKind.PODCAST, paused = true)

    @Test
    fun continueTotumKeepsTheVideoPlayingDuringTheWalkingBreak() = continueCurrent(MediaKind.VIDEO, paused = false)

    private fun continueCurrent(kind: MediaKind, paused: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val playback = (context as TotumApplication).container.playbackController
        ActivityScenario.launch<MainActivity>(android.content.Intent(context, MainActivity::class.java)).use {
            compose.waitUntil(10_000) { playback.player != null }
            val file = fixture(kind)
            val item = MediaItem(
                MediaItemId("exsurge-continue-${kind.name}"),
                SourceId("test"),
                "Continue Totum test",
                publishedAt = null,
                duration = null
            )
            val beforeSkipSilence = playback.state.value?.skipSilence ?: false
            val preferences = (context as TotumApplication).container.appPreferences
            val beforeRewind = preferences.settings.value.rewindOnResume
            try {
                instrumentation.runOnMainSync {
                    preferences.setRewindOnResume(false)
                    playback.setSkipSilence(false)
                    playback.play(
                        item,
                        kind = kind,
                        localPath = file.absolutePath,
                        startPositionMs = 10_000,
                        skipSegments = emptyList(),
                        subtitles = emptyList(),
                    )
                }
                compose.waitUntil(10_000) { playback.state.value?.let { it.itemId == item.id && it.isPlaying } == true }
                compose.waitUntil(10_000) { (playback.state.value?.positionMs ?: 0) >= PLAYED_BEFORE_PAUSE_MS }
                if (paused) {
                    instrumentation.runOnMainSync { playback.setPlaying(false) }
                    compose.waitUntil(5_000) { playback.state.value?.wantsToPlay == false }
                }
                val position = playback.state.value!!.positionMs
                Thread.sleep(LONGER_THAN_A_QUICK_PAUSE_MS)
                ActivityScenario.launch<TakeoverActivity>(TakeoverActivity.intent(context)).use {
                    compose.onNodeWithTag("exsurge-continue").performScrollTo()
                    capture()
                    compose.onNodeWithTag("exsurge-continue").performClick()
                    compose.waitUntil(5_000) {
                        exsurge.view.value.memory.state !is ExsurgeState.Summoned &&
                            playback.state.value?.let { it.itemId == item.id && it.isPlaying } == true
                    }
                }
                assertNotRestarted(kind, paused, position, playback.state.value!!)
                assertEquals(item.id, playback.state.value!!.itemId)
                instrumentation.runOnMainSync { playback.setPlaying(false) }
                compose.waitUntil(5_000) { playback.state.value?.wantsToPlay == false }
                instrumentation.runOnMainSync { exsurge.dispatch(ExsurgeEvent.TurnOff, "test") }
                compose.waitForIdle()
                assertEquals(false, playback.state.value!!.wantsToPlay)
            } finally {
                instrumentation.runOnMainSync {
                    preferences.setRewindOnResume(beforeRewind)
                    playback.setPlaying(false)
                    playback.setSkipSilence(beforeSkipSilence)
                    playback.player?.stop()
                    playback.player?.clearMediaItems()
                }
                file.delete()
            }
        }
    }

    private fun assertNotRestarted(kind: MediaKind, paused: Boolean, position: Long, after: PlaybackState) {
        android.util.Log.i(
            "dewidebug",
            "continueCurrent kind=$kind paused=$paused before=${position}ms after=${after.positionMs}ms " +
                "playing=${after.isPlaying} wants=${after.wantsToPlay} item=${after.itemId.value}",
        )
        assertTrue(
            "the current item was restarted: ${position}ms before Continue, ${after.positionMs}ms after " +
                "(playing=${after.isPlaying}, wantsToPlay=${after.wantsToPlay})",
            after.positionMs >= position - RESUME_JITTER_MS,
        )
    }

    private fun fixture(kind: MediaKind): File {
        val file = File(context.cacheDir, "exsurge-continue-${kind.name}")
        if (kind == MediaKind.PODCAST) {
            file.writeBytes(SilentWav.bytes(90))
        } else {
            InstrumentationRegistry.getInstrumentation().context.assets.open("clip.mp4").use { input ->
                file.outputStream().use(input::copyTo)
            }
        }
        return file
    }

    private fun capture() {
        compose.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.uiAutomation.waitForIdle(500, 5_000)
        val width = context.resources.displayMetrics.widthPixels
        val file = File(context.cacheDir, "exsurge-continue-$width.png")
        instrumentation.uiAutomation.takeScreenshot().let { bitmap ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }

    @Test
    fun skipFromTheTakeoverRecordsItAndRestartsTheClock() {
        ActivityScenario.launch<TakeoverActivity>(TakeoverActivity.intent(context)).use {
            compose.onNodeWithTag("exsurge-skip").performScrollTo().performClick()
            compose.waitUntil(5_000) {
                val state = exsurge.view.value.memory.state
                state is ExsurgeState.Sitting || state is ExsurgeState.Dormant
            }
        }
        assertTrue(exsurge.view.value.stats.today.skipped >= 1)
    }
}

private const val PLAYED_BEFORE_PAUSE_MS = 10_300L
private const val LONGER_THAN_A_QUICK_PAUSE_MS = 4_000L
private const val RESUME_JITTER_MS = 1_000L
