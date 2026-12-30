package com.dewijones92.totum.clock

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.support.ActivityWatch
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.ui.TestShots
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ATimerEndsWithTheScreenOffTest {

    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = (context as TotumApplication).container.clock
    private val before = clock.view.value
    private val pages = ActivityWatch(ClockActivity::class.java)
    private val mine = mutableListOf<String>()

    @Before
    fun watch() = (context as Application).registerActivityLifecycleCallbacks(pages)

    @After
    fun putBack() {
        mine.forEach { clock.tell(ClockEvent.Remove(it), "test over") }
        clock.tell(ClockEvent.Choose(before.choices), "test over")
        PhoneInHand.wake()
        PhoneInHand.shell("input keyevent KEYCODE_HOME")
        (context as Application).unregisterActivityLifecycleCallbacks(pages)
    }

    private fun start(seconds: Int): String {
        val id = clock.start(ReadyTimer.MEAL.face, seconds * TimerLengths.SECOND_MS, "test")
        return requireNotNull(id).also(mine::add)
    }

    private fun end(id: String) = clock.view.value.timer(id)?.state as? TimerState.Ended

    private fun notices(id: String) = context.getSystemService(NotificationManager::class.java).activeNotifications
        .filter { it.tag == ClockNotifications.goingKey(id).tag || it.tag == ClockNotifications.endedKey(id).tag }

    @Test
    fun itSoundsOnTimeShowsItselfAndGoesQuietByItself() {
        clock.tell(ClockEvent.Choose(before.choices.copy(endSoundSeconds = SOUND_SECONDS)), "test")
        PhoneInHand.shell("input keyevent KEYCODE_HOME")
        val id = start(TIMER_SECONDS)
        assertTrue("no notification with the time left", PhoneInHand.eventually { notices(id).isNotEmpty() })
        PhoneInHand.sleep()

        assertTrue("it did not end", PhoneInHand.eventually(ENDS_WITHIN_MS) { end(id) != null })
        val end = end(id)!!
        Log.i(TAG, "dewidebug ended $end; sounding=${clock.sounding.value} screenOn=${PhoneInHand.screenOn}")
        assertEquals(EndedHow.ON_TIME, end.how)
        assertTrue("it was ${end.lateMs}ms late", end.lateMs < AT_MOST_LATE_MS)
        assertTrue("no alarm sound", PhoneInHand.eventually { PhoneInHand.anAlarmSounds })
        assertTrue("the screen stayed off", PhoneInHand.eventually { PhoneInHand.screenOn })
        assertTrue("the end is not shown: ${PhoneInHand.inFront()}", PhoneInHand.eventually { pages.inFront })
        TestShots.take("end-after-screen-off")

        assertTrue("it never went quiet", PhoneInHand.eventually(QUIET_WITHIN_MS) { clock.sounding.value.isEmpty() })
        assertTrue("an alarm still sounds", PhoneInHand.eventually { !PhoneInHand.anAlarmSounds })
        assertTrue("the end is gone from the screen", end(id) != null)
        assertTrue("no notification says it ended", PhoneInHand.eventually { notices(id).isNotEmpty() })
    }

    @Test
    fun aPausedTimerDoesNotSound() {
        val id = start(SHORT_SECONDS)
        clock.tell(ClockEvent.Timer(id, TimerAsk.Pause), "test")
        PhoneInHand.sleep()
        assertFalse(PhoneInHand.eventually(SHORT_SECONDS * 2 * TimerLengths.SECOND_MS) { end(id) != null })
        assertTrue(id !in clock.sounding.value)
    }

    @Test
    fun aPauseEndsByItselfWithTheScreenOff() {
        val id = start(LONG_SECONDS)
        clock.tell(ClockEvent.Timer(id, TimerAsk.PauseFor(PAUSE_SECONDS * TimerLengths.SECOND_MS)), "test")
        PhoneInHand.sleep()
        val wentOn = PhoneInHand.eventually(ENDS_WITHIN_MS) { clock.view.value.timer(id)?.running == true }
        assertTrue("it did not go on", wentOn)
        assertTrue("no soft sign", PhoneInHand.eventually { PhoneInHand.anAlarmSounds })
        assertTrue("the soft sign never ended", PhoneInHand.eventually { !PhoneInHand.anAlarmSounds })
        val paused = clock.view.value.timer(id)?.tally?.pausedMs
        assertEquals(PAUSE_SECONDS * TimerLengths.SECOND_MS, paused)
        assertFalse("it lit the screen", PhoneInHand.screenOn)
    }

    private companion object {
        const val TAG = "ATimerEnds"
        const val TIMER_SECONDS = 12
        const val SHORT_SECONDS = 4
        const val LONG_SECONDS = 600
        const val PAUSE_SECONDS = 8
        const val SOUND_SECONDS = 15
        const val ENDS_WITHIN_MS = 40_000L
        const val AT_MOST_LATE_MS = 5_000L
        const val QUIET_WITHIN_MS = 40_000L
    }
}
