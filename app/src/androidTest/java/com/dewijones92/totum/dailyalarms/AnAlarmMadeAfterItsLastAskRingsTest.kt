package com.dewijones92.totum.dailyalarms

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.playback.PlaybackInterruption
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.support.ActivityWatch
import com.dewijones92.totum.support.KeyboardOnTheScreen
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.support.PhoneInHand.eventually
import com.dewijones92.totum.support.TypedTime
import com.dewijones92.totum.ui.TestShots
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.TimeZone

/** The page, Android's own alarm clock, the ring service and the ring screen; only the time zone is chosen here. */
@RunWith(AndroidJUnit4::class)
class AnAlarmMadeAfterItsLastAskRingsTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule(order = KeyboardOnTheScreen.BEFORE_THE_PAGE)
    val keyboard = KeyboardOnTheScreen()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val alarms = (context as TotumApplication).container.dailyAlarms
    private val ports = AndroidDailyAlarmPorts(context, underInstrumentation = { false }) {
        PlaybackInterruption(FakePlaybackController(), DailyAlarmController.TAG)
    }
    private val ringScreen = ActivityWatch(RingActivity::class.java)
    private val foundZone = TimeZone.getDefault()
    private val foundAlarms = alarms.view.value.alarms.map { it.id }
    private val madeHere get() = alarms.view.value.alarms.filterNot { it.id in foundAlarms }
    private var page: ActivityScenario<DailyAlarmsActivity>? = null

    @Before
    fun makeItEveningHere() {
        val hoursFromUtc = EVENING - Instant.now().atZone(ZoneOffset.UTC).hour
        val offset = if (hoursFromUtc > MOST_HOURS_AHEAD) hoursFromUtc - HOURS_A_DAY else hoursFromUtc
        TimeZone.setDefault(TimeZone.getTimeZone("GMT%+03d:00".format(offset)))
        PhoneInHand.wake()
        (context as Application).registerActivityLifecycleCallbacks(ringScreen)
    }

    @After
    fun tidy() {
        TimeZone.setDefault(foundZone)
        madeHere.forEach { made ->
            ports.stopRinging(made.id)
            alarms.remove(made.id, "test")
        }
        page?.close()
        (context as Application).unregisterActivityLifecycleCallbacks(ringScreen)
    }

    @Test
    fun setOnThePageItRingsAtItsTimeAndCanBeStopped() {
        assertTrue("the time zone was not taken", alarms.localNow().hour in EVENING..EVENING + 1)
        page = ActivityScenario.launch(DailyAlarmsActivity::class.java)
        val at = alarms.localNow().plusMinutes(DUE_IN_MIN).toLocalTime()

        makeItOnThePage(at)

        val made = madeHere.single()
        assertEquals(at.withSecond(0).withNano(0), made.defaultTime)
        assertTrue("its last ask is still to come, so this shows nothing", made.lastAskAt < LocalTime.of(EVENING, 0))
        val set = alarms.view.value.state(made.id)
        assertTrue("the page said it was set, but it is $set", set is DayState.Set)
        compose.onNodeWithTag("dailyalarm-card-${made.id}").performScrollTo()
        TestShots.take("alarm-made-after-the-last-ask")

        val due = eventually(DUE_WITHIN_MS) { alarms.view.value.state(made.id) is DayState.Ringing }
        assertTrue("it did not ring: ${alarms.view.value.state(made.id)}", due)
        ports.ring(made, made.defaultTime)
        assertTrue("the alarm made no sound", eventually { PhoneInHand.anAlarmSounds })
        val dismiss = context.getString(R.string.dailyalarm_dismiss)
        assertTrue(
            "nothing on the screen can stop the alarm",
            eventually { ringScreen.inFront && PhoneInHand.whereOnTheScreen(dismiss) != null },
        )
        PhoneInHand.touch(checkNotNull(PhoneInHand.whereOnTheScreen(dismiss)))
        assertTrue("Dismiss did not end it", eventually { alarms.view.value.state(made.id) is DayState.Done })
        assertTrue("Dismiss left it sounding", eventually { !PhoneInHand.anAlarmSounds })
    }

    private fun makeItOnThePage(at: LocalTime) {
        Log.i(DailyAlarmController.TAG, "dewidebug test: making an alarm for $at, and it is ${alarms.localNow()}")
        compose.onNodeWithTag(NEW_ALARM_TAG).performClick()
        compose.onNodeWithTag("new-repeat-every_day").performScrollTo().performClick()
        compose.onNodeWithTag(NEW_ALARM_PICK_TIME_TAG).performScrollTo().performClick()
        val typed = TypedTime(compose, keyboard)
        typed.typeInstead()
        typed.typeHours("%02d".format(at.hour))
        typed.otherField()
        typed.typeMinutes("%02d".format(at.minute))
        typed.take()
        compose.onNodeWithTag(NEW_ALARM_SET_TAG).performScrollTo().performClick()
        compose.waitUntil(SET_WITHIN_MS) { madeHere.isNotEmpty() }
        compose.waitForIdle()
    }

    private companion object {
        const val EVENING = 18
        const val HOURS_A_DAY = 24
        const val MOST_HOURS_AHEAD = 12
        const val DUE_IN_MIN = 2L
        const val DUE_WITHIN_MS = 150_000L
        const val SET_WITHIN_MS = 5_000L
    }
}
