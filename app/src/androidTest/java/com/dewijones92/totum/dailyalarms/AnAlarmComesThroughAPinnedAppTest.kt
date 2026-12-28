package com.dewijones92.totum.dailyalarms

import android.app.Application
import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.kids.AndroidPhoneSound
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.VisitLength
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.pastTheLessons
import com.dewijones92.totum.ownvoice.OwnRecordings
import com.dewijones92.totum.ownvoice.OwnVoice
import com.dewijones92.totum.ownvoice.OwnVoiceStep
import com.dewijones92.totum.ownvoice.StandInMicrophone
import com.dewijones92.totum.ownvoice.WhyStopped
import com.dewijones92.totum.playback.PlaybackInterruption
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.reminders.kit.FirstTouches
import com.dewijones92.totum.reminders.kit.OverAPin
import com.dewijones92.totum.settings.PlaybackMode
import com.dewijones92.totum.support.ActivityWatch
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.OwnScreen
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.support.PhoneInHand.eventually
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.kids.KIDS_CARD_TAG
import com.dewijones92.totum.ui.kids.KIDS_EVENING_TAG
import com.dewijones92.totum.ui.kids.KIDS_FRIEND_TAG
import com.dewijones92.totum.ui.kids.KIDS_JOURNEY_TAG
import com.dewijones92.totum.ui.kids.KIDS_STOP_TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class AnAlarmComesThroughAPinnedAppTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val container = (context as TotumApplication).container
    private val alarms = container.dailyAlarms
    private var interruption = PlaybackInterruption(FakePlaybackController(), DailyAlarmController.TAG)
    private val ports = AndroidDailyAlarmPorts(context, underInstrumentation = { false }) { interruption }
    private val ringScreen = ActivityWatch(RingActivity::class.java)
    private val app = ActivityWatch(MainActivity::class.java)
    private val dismiss = context.getString(R.string.dailyalarm_dismiss)
    private lateinit var main: ActivityScenario<MainActivity>
    private var ringing: String? = null
    private var animationsWere: Float? = null

    @Before
    fun openTheApp() {
        PhoneInHand.wake()
        listOf(ringScreen, app).forEach((context as Application)::registerActivityLifecycleCallbacks)
        main = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tidy() {
        ringing?.let { id ->
            ports.stopRinging(id)
            if (alarms.view.value.alarms.any { it.id == id }) alarms.cancelOneOff(id, "test")
        }
        PhoneInHand.wake()
        container.kidLock.unlock("test")
        PhoneInHand.leaveThePin()
        PhoneInHand.shell("settings put system font_scale 1.0")
        animationsWere?.let { PhoneInHand.shell("$ANIMATIONS $it") }
        main.close()
        listOf(ringScreen, app).forEach((context as Application)::unregisterActivityLifecycleCallbacks)
    }

    @Test
    fun notPinnedItRingsInATaskOfItsOwnAndTheFirstTouchStopsIt() {
        ring()
        assertItCanBeStopped()
        assertNotEquals("it opened inside the app", app.task, ringScreen.task)
        touchDismiss()
        assertItStopped()
    }

    @Test
    fun notPinnedWithTheScreenOffItWakesThePhone() {
        ring { PhoneInHand.sleep() }
        assertItCanBeStopped()
        assertNotEquals("it opened inside the app", app.task, ringScreen.task)
    }

    @Test
    fun whenAndroidDoesNotAnswerAboutThePinTheAlarmStillRingsAndCanBeStopped() {
        OverAPin.askAndroid = { error("Android does not answer") }
        try {
            assertFalse("no answer counts as not pinned", OverAPin.pinned(context))
            ring()
            assertItCanBeStopped()
            assertNotEquals("it did not open the ordinary way", app.task, ringScreen.task)
            touchDismiss()
            assertItStopped()
        } finally {
            OverAPin.askAndroid = OverAPin.theRealAnswer
        }
    }

    @Test
    fun pinnedItRingsOverTheAppAndAfterwardsTheAppIsBackAndStillPinned() {
        PhoneInHand.pin(app.task)
        ring()
        assertItCanBeStopped()
        TestShots.take("alarm-over-a-pinned-app")
        assertEquals("only a page in the pinned task is let through", app.task, ringScreen.task)
        letTheFirstMomentsPass()
        touchDismiss()
        assertItStopped()
        assertTrue("the app is not back", eventually { app.inFront })
        assertTrue("the pin was lifted", PhoneInHand.pinned)
    }

    @Test
    fun pinnedWithTheScreenOffItWakesThePhoneAndCanBeStopped() {
        PhoneInHand.pin(app.task)
        ring { PhoneInHand.sleep() }
        assertItCanBeStopped()
        letTheFirstMomentsPass()
        touchDismiss()
        assertItStopped()
        assertTrue("the app is not back", eventually { app.inFront })
        assertTrue("the pin was lifted", PhoneInHand.pinned)
    }

    @Test
    fun whoeverIsTappingWhenItAppearsDoesNotStopIt() {
        ring()
        assertItCanBeStopped()
        val button = checkNotNull(PhoneInHand.whereOnTheScreen(dismiss))
        touchDismiss()
        assertItStopped()

        PhoneInHand.pin(app.task)
        ring()
        val opens = eventually {
            PhoneInHand.touch(button)
            ringScreen.inFront
        }
        assertTrue("the ring screen did not open", opens)
        val tapsUntil = SystemClock.uptimeMillis() + FirstTouches.SETTLES_MS / 2
        while (SystemClock.uptimeMillis() < tapsUntil) {
            PhoneInHand.touch(button)
            Thread.sleep(BETWEEN_TAPS_MS)
        }
        PhoneInHand.shell("input keyevent KEYCODE_BACK")
        assertTrue("a tap as it appeared stopped it", alarms.ringingNow)
        assertItCanBeStopped()

        letTheFirstMomentsPass()
        PhoneInHand.touch(button)
        assertItStopped()
    }

    @Test
    fun whenThePinIsLeftWhileItRingsTheWayToStopItStays() {
        PhoneInHand.pin(app.task)
        ring()
        assertItCanBeStopped()
        PhoneInHand.leaveThePin()
        assertItCanBeStopped()
        letTheFirstMomentsPass()
        touchDismiss()
        assertItStopped()
    }

    @Test
    fun whenTheAppIsPinnedWhileItAlreadyRingsTheWayToStopItComesAlong() {
        ring()
        assertItCanBeStopped()
        PhoneInHand.pin(app.task)
        assertTrue("it was left behind the pin", eventually { ringScreen.task == app.task })
        assertItCanBeStopped()
        letTheFirstMomentsPass()
        touchDismiss()
        assertItStopped()
        assertTrue("the pin was lifted", PhoneInHand.pinned)
    }

    @Test
    fun whenThePinIsTakenLongAfterTheAppCameToTheFrontTheWayToStopItComesAlongToo() {
        ring()
        assertItCanBeStopped()
        PhoneInHand.bringForward(app.task)
        assertTrue("the app is not in front", eventually { app.inFront })
        Thread.sleep(SOMEBODY_READS_THE_QUESTION_MS)
        PhoneInHand.pin(app.task)
        assertTrue("it was left behind the pin", eventually { ringScreen.task == app.task })
        assertItCanBeStopped()
        letTheFirstMomentsPass()
        touchDismiss()
        assertItStopped()
    }

    @Test
    fun underTheKidLocksOwnPinItRingsAndTheChildIsBackInTheLock() {
        kidLockWithItsOwnPin()
        ring()
        assertItCanBeStopped()
        TestShots.take("alarm-over-the-kid-lock")
        letTheFirstMomentsPass()
        touchDismiss()
        assertItStopped()
        assertTrue("the app is not back", eventually { app.inFront })
        assertTrue("the lock or its pin is gone", container.kidLock.locked.value && PhoneInHand.pinned)
    }

    @Test
    fun overTheKidsGamesItRingsAndTheGamesAreBackAfterwards() {
        kidLockWithItsOwnPin { onMain { container.kidsCorner.start("test") } }
        ring()
        assertItCanBeStopped()
        TestShots.take("alarm-over-the-games")
        letTheFirstMomentsPass()
        touchDismiss()
        assertItStopped()
        assertTrue("the app is not back", eventually { app.inFront })
        assertTrue("the lock or its pin is gone", container.kidLock.locked.value && PhoneInHand.pinned)
        assertEquals(LockedOver.GAMES, container.kidLock.over.value)
        TestShots.take("alarm-over-the-games-afterwards")
    }

    @Test
    fun inTheMiddleOfTheTrainsJourneyItRingsAndTheGamesAreBackAfterwards() {
        val moves = Settings.Global.ANIMATOR_DURATION_SCALE
        animationsWere = Settings.Global.getFloat(context.contentResolver, moves, 1f)
        PhoneInHand.shell("$ANIMATIONS 1")
        onMain { container.kidsCorner.pastTheLessons() }
        kidLockWithItsOwnPin { onMain { container.kidsCorner.start("test") } }
        fun cards() = OwnScreen.tagged(KIDS_CARD_TAG)
        fun rolling() = OwnScreen.tagged(KIDS_JOURNEY_TAG).isNotEmpty()
        assertTrue("no map", eventually { OwnScreen.tagged(THE_GAMES).isNotEmpty() })
        PhoneInHand.touch(OwnScreen.tagged(THE_GAMES).single())
        assertTrue("no games", eventually { cards().size == Game.entries.size })
        PhoneInHand.touch(OwnScreen.tagged("$KIDS_CARD_TAG${Game.LISTEN.ordinal}").single())
        assertTrue("no pictures", eventually { cards().size == PICTURES })
        val pictures = cards()
        pictures.dropLast(1).forEach(PhoneInHand::touch)
        ring(asItComes = { assertTrue("the alarm did not come on the way", rolling()) }) {
            PhoneInHand.touch(pictures.last())
            assertTrue("the train did not leave", eventually { rolling() })
        }
        assertItCanBeStopped()
        TestShots.take("alarm-over-the-journey")
        letTheFirstMomentsPass()
        touchDismiss()
        assertItStopped()
        assertTrue("the app is not back", eventually { app.inFront })
        assertTrue("the lock or its pin is gone", container.kidLock.locked.value && PhoneInHand.pinned)
        val arrived = eventually(JOURNEY_WITHIN_MS) { !rolling() && cards().size == Game.entries.size }
        assertTrue("the train never came to the meadow", arrived)
        assertTrue("nobody got off", OwnScreen.tagged(KIDS_FRIEND_TAG).isNotEmpty())
        TestShots.take("alarm-over-the-journey-afterwards")
    }

    @Test
    fun inTheEveningAtTheEndOfAVisitItRingsAndTheEveningIsBackAfterwards() {
        val corner = container.kidsCorner
        val length = corner.settings.value.visit
        val clock = corner.now
        val opened = clock()
        try {
            onMain { corner.change("test") { it.copy(visit = VisitLength.SHORT) } }
            corner.now = { opened }
            kidLockWithItsOwnPin {
                onMain {
                    corner.start("test")
                    corner.now = { opened + Duration.ofHours(1).toMillis() }
                }
            }
            fun evening() = OwnScreen.tagged(KIDS_EVENING_TAG).isNotEmpty()
            assertTrue("no evening", eventually { evening() })
            ring()
            assertItCanBeStopped()
            TestShots.take("alarm-over-the-evening")
            letTheFirstMomentsPass()
            touchDismiss()
            assertItStopped()
            assertTrue("the evening is not back", eventually { app.inFront && evening() })
            assertTrue("the lock or its pin is gone", container.kidLock.locked.value && PhoneInHand.pinned)
        } finally {
            corner.now = clock
            onMain { corner.change("test") { it.copy(visit = length) } }
        }
    }

    @Test
    fun theGamesPauseAnotherAppsMusicAndTakeNothingFromAnAlarm() {
        val audio = context.getSystemService(AudioManager::class.java)
        val heard = CopyOnWriteArrayList<Int>()
        val volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        val music = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setOnAudioFocusChangeListener { heard += it }
            .build()
        assertEquals(AudioManager.AUDIOFOCUS_REQUEST_GRANTED, audio.requestAudioFocus(music))
        try {
            kidLockWithItsOwnPin { onMain { container.kidsCorner.start("test") } }
            assertTrue("the music was not told to pause: $heard", eventually { AudioManager.AUDIOFOCUS_LOSS in heard })
            ring()
            assertItCanBeStopped()
            assertFalse("the games speak under an alarm", theGamesSpeak())
            assertTrue("the alarm fell silent", PhoneInHand.anAlarmSounds)
            assertEquals("the alarm's volume was changed", volume, audio.getStreamVolume(AudioManager.STREAM_ALARM))
            letTheFirstMomentsPass()
            touchDismiss()
            assertItStopped()
            assertTrue("the games stay silent after the alarm", eventually { theGamesSpeak() })
        } finally {
            audio.abandonAudioFocusRequest(music)
        }
    }

    @Test
    fun anAlarmEndsARecordingOfOnesOwnVoiceAndNothingIsKept() {
        val folder = File(context.cacheDir, "own-voice-under-an-alarm")
        val scope = MainScope()
        val clip = Clip(WordId("dog"), Language.WELSH)
        val own = OwnVoice(
            OwnRecordings(folder),
            StandInMicrophone(),
            AndroidPhoneSound(context, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE),
            container.kidLock.locked,
            alarms.view.map { it.ringing },
            scope,
        )
        try {
            onMain { own.record(clip) }
            assertEquals(OwnVoiceStep.Recording(clip), own.step.value)
            ring()
            assertItCanBeStopped()
            assertEquals(OwnVoiceStep.Stopped(clip, WhyStopped.ALARM), own.step.value)
            assertEquals("something was kept", emptyList<String>(), folder.list().orEmpty().toList())
            touchDismiss()
            assertItStopped()
        } finally {
            onMain { own.leave() }
            scope.cancel()
            folder.deleteRecursively()
        }
    }

    @Test
    fun overAVideoInTheKidLockTheVideoStopsForTheAlarmAndGoesOnAfterwards() {
        val clip = File(context.cacheDir, "alarm-over-a-video.mp4")
        InstrumentationRegistry.getInstrumentation().context.assets.open("clip.mp4")
            .use { input -> clip.outputStream().use(input::copyTo) }
        interruption = PlaybackInterruption(container.playbackController, DailyAlarmController.TAG)
        try {
            assertTrue("no player", eventually { container.playbackController.player != null })
            onMain {
                container.appPreferences.setPlaybackMode(PlaybackMode.VIDEO)
                container.playbackQueue.peek(video(clip))
            }
            assertTrue("the video did not start", eventually { theVideo?.let { it.isPlaying && it.hasVideo } == true })
            kidLockWithItsOwnPin()
            TestShots.take("alarm-over-a-video-1-before")
            ring()
            assertItCanBeStopped()
            TestShots.take("alarm-over-a-video-2-ringing")
            assertFalse("the video plays under the alarm", theVideo?.isPlaying == true)
            letTheFirstMomentsPass()
            touchDismiss()
            assertItStopped()
            assertTrue("the video did not go on", eventually { theVideo?.isPlaying == true && app.inFront })
            assertTrue("the lock or its pin is gone", container.kidLock.locked.value && PhoneInHand.pinned)
            TestShots.take("alarm-over-a-video-3-after")
        } finally {
            onMain {
                container.playbackQueue.clear()
                container.playbackController.player?.stop()
                container.playbackController.player?.clearMediaItems()
                container.appPreferences.setPlaybackMode(PlaybackMode.AUTO)
            }
            clip.delete()
        }
    }

    @Test
    fun aKidLockLeftWhileAnAlarmRangIsLeftWhenItStops() {
        kidLockWithItsOwnPin()
        ring()
        assertItCanBeStopped()
        PhoneInHand.leaveThePin()
        letTheFirstMomentsPass()
        touchDismiss()
        assertItStopped()
        assertTrue("it asked to be pinned again", eventually { !container.kidLock.locked.value })
        assertFalse(PhoneInHand.pinned)
    }

    @Test
    fun withTheLargestLettersItCanStillBeStopped() {
        PhoneInHand.shell("settings put system font_scale 2.0")
        assertTrue(eventually { app.inFront })
        PhoneInHand.pin(app.task)
        ring()
        assertItCanBeStopped()
        TestShots.take("alarm-over-a-pinned-app-largest-letters")
    }

    private fun theGamesSpeak(): Boolean {
        val voice = container.kidsCorner.inTheGames
        var speaks = false
        onMain {
            voice.say(listOf(Clip(WordId("dog"), Language.WELSH)))
            speaks = voice.saying.value != null
        }
        return speaks
    }

    private val theVideo get() = container.playbackController.state.value?.takeIf { it.itemId == VIDEO }

    private fun video(clip: File) = PlayableItem(
        MediaItem(VIDEO, SourceId("test:alarm"), "A video", publishedAt = null, duration = 90.seconds),
        PlayHandle.LocalVideo(clip.absolutePath),
    )

    private fun onMain(does: suspend () -> Unit) = runBlocking(Dispatchers.Main) { does() }

    private fun kidLockWithItsOwnPin(lock: () -> Unit = { container.kidLock.lock("test") }) {
        lock()
        assertTrue(
            "Android's own question about pinning was not answered",
            eventually {
                PhoneInHand.whereOnTheScreen(ANDROIDS_YES)?.let(PhoneInHand::touch)
                PhoneInHand.pinned
            },
        )
        assertTrue("the kid lock did not see its pin", eventually { container.kidLock.pinnedBySystem.value })
    }

    private fun ring(asItComes: () -> Unit = {}, meanwhile: () -> Unit = {}) {
        val at = alarms.localNow().plusSeconds(ANDROIDS_SOONEST_S)
        assertTrue("no alarm was set", alarms.addOneOff(LABEL, at.toLocalDate(), at.toLocalTime(), "test"))
        val set = alarms.view.value.alarms.last { it.isOneOff && it.label == LABEL }
        ringing = set.id
        meanwhile()
        val due = eventually(DUE_WITHIN_MS) { alarms.view.value.state(set.id) is DayState.Ringing }
        assertTrue("Android's alarm clock never came: ${alarms.view.value.state(set.id)}", due)
        val late = Duration.between(at, alarms.localNow()).toMillis()
        Log.i(DailyAlarmController.TAG, "dewidebug test: the alarm was seen ${late}ms after its time")
        asItComes()
        ports.ring(set, set.defaultTime)
    }

    private fun assertItCanBeStopped() {
        assertTrue("the alarm made no sound", eventually { PhoneInHand.anAlarmSounds })
        val stoppable = eventually { ringScreen.inFront && PhoneInHand.whereOnTheScreen(dismiss) != null }
        Log.i(
            DailyAlarmController.TAG,
            "dewidebug test: ring screen in front=${ringScreen.inFront} task=${ringScreen.task} app=${app.task} " +
                "pinned=${PhoneInHand.pinned} screenOn=${PhoneInHand.screenOn}",
        )
        if (!stoppable) TestShots.take("alarm-that-cannot-be-stopped")
        assertTrue("nothing on the screen can stop the alarm", stoppable)
    }

    private fun letTheFirstMomentsPass() = Thread.sleep(FirstTouches.SETTLES_MS)

    private fun touchDismiss() = PhoneInHand.touch(checkNotNull(PhoneInHand.whereOnTheScreen(dismiss)))

    private fun assertItStopped() {
        assertTrue("Dismiss did not stop it", eventually { !alarms.ringingNow })
        assertTrue("it still sounds", eventually { !PhoneInHand.anAlarmSounds })
        ringing?.let(ports::stopRinging)
        assertTrue("the ring screen stayed", eventually { !ringScreen.inFront })
    }

    private companion object {
        val VIDEO = MediaItemId("alarm-over-a-video")
        const val LABEL = DailyAlarmController.ONE_OFF_TITLE
        const val BETWEEN_TAPS_MS = 50L
        const val ANDROIDS_YES = "Got it"
        const val ANDROIDS_SOONEST_S = 5L
        const val SOMEBODY_READS_THE_QUESTION_MS = 6_000L
        const val DUE_WITHIN_MS = 60_000L
        const val THE_GAMES = "${KIDS_STOP_TAG}games"
        const val JOURNEY_WITHIN_MS = 15_000L
        const val PICTURES = 6
        const val ANIMATIONS = "settings put global ${Settings.Global.ANIMATOR_DURATION_SCALE}"
    }
}
