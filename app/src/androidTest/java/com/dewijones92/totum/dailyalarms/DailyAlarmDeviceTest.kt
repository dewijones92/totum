package com.dewijones92.totum.dailyalarms

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.notifications.NoticeKey
import com.dewijones92.totum.playback.PlaybackInterruption
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.support.keepsScreenOn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class DailyAlarmDeviceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val notifications = DailyAlarmNotifications(context)
    private val alarm = DailyAlarm(id = DailyAlarmController.PICKUP_ID, enabled = true)
    private val zone = ZoneId.of("Europe/London")

    @After
    fun tidy() {
        notifications.hideQuestion(alarm.id)
        RingService.stop(context, alarm.id)
        RingService.stop(context, DailyAlarm.FRIDGE_ID)
        putTheRealBoardBack()
    }

    private fun putTheRealBoardBack() {
        val real = (context as TotumApplication).container.dailyAlarms.board()
        AlarmBoardService.reconcile(context, real)
        val deadline = System.currentTimeMillis() + RESTORE_MS
        var steadyPolls = 0
        while (System.currentTimeMillis() < deadline && steadyPolls < STEADY_POLLS) {
            Thread.sleep(RESTORE_POLL_MS)
            if (wordsOfThePostedBoard() == wordsOf(real)) {
                steadyPolls++
            } else {
                steadyPolls = 0
                AlarmBoardService.reconcile(context, real)
            }
        }
        assertEquals(
            "the real board was not back up before the next test started",
            wordsOf(real),
            wordsOfThePostedBoard(),
        )
    }

    /** The app's real board has the same id, and at some hour the same title: only all the words tell them apart. */
    private fun Notification.words(): List<String> =
        listOf("android.title", "android.bigText").map { extras.getCharSequence(it).toString() } +
            actions.orEmpty().map { it.title.toString() }

    private fun wordsOf(board: AlarmBoard): List<String> = notifications.board(board).words()

    private fun postedBoard(): Notification? = manager.activeNotifications
        .firstOrNull { it.id == DailyAlarmNotifications.BOARD_ID && it.tag == null }?.notification

    private fun wordsOfThePostedBoard(): List<String>? = postedBoard()?.words()

    private fun pinned(board: AlarmBoard): Notification {
        val wanted = wordsOf(board)
        AlarmBoardService.reconcile(context, board)
        val deadline = System.currentTimeMillis() + WAIT_MS
        var posted = postedBoard()
        while (posted?.words() != wanted && System.currentTimeMillis() < deadline) {
            Thread.sleep(POLL_MS)
            posted = postedBoard()
        }
        assertEquals("the board of this test was never up", wanted, posted?.words())
        return posted!!
    }

    @Test
    fun theQuestionOffersYesOtherTimeAndNo() {
        notifications.showQuestion(alarm, LocalTime.of(17, 30), last = false)
        val posted = waitFor(DailyAlarmNotifications.questionKey(alarm.id))!!
        assertEquals("❓ Pick up time: alarm at 17:30 today?", posted.extras.getString("android.title"))
        assertEquals(listOf("Yes, 17:30", "Other time", "No"), posted.actions.map { it.title.toString() })
    }

    @Test
    fun theBoardIsOnePinnedNotificationSoonestFirst() {
        val monday = LocalDate.of(2026, 10, 5)
        val gym = DailyAlarm(id = "gym", label = "Gym bag", enabled = true, defaultTime = LocalTime.of(18, 0))
        val board = alarmBoard(
            listOf(gym, alarm),
            mapOf(alarm.id to DayState.Set(monday, LocalTime.of(17, 30)), gym.id to DayState.Asking(monday, asks = 1)),
            ZonedDateTime.of(monday.atTime(14, 0), zone).toInstant(),
            zone,
        )

        val posted = pinned(board)

        assertEquals("Next: Pick up time 17:30", posted.extras.getString("android.title"))
        val lines = posted.extras.getCharSequence("android.bigText").toString().lines()
        assertTrue(lines[0], lines[0].startsWith("17:30 Pick up time"))
        assertTrue(lines[1], lines[1].startsWith("18:00 Gym bag"))
        assertEquals(
            listOf("Change 17:30", "Cancel 17:30", "⚡ Quick alarm"),
            posted.actions.map { it.title.toString() }
        )
        assertTrue("pinned by a foreground service", posted.flags and Notification.FLAG_FOREGROUND_SERVICE != 0)
        assertTrue("swiping it away puts it back", posted.deleteIntent?.isBroadcast == true)
        val channel = manager.getNotificationChannel(posted.channelId)
        assertEquals(
            "high, so it sits at the top of the shade and the lock screen and can pop down (ADR 54)",
            NotificationManager.IMPORTANCE_HIGH,
            channel.importance
        )
        assertTrue(
            "the channel does not hide it on the lock screen",
            channel.lockscreenVisibility !in setOf(Notification.VISIBILITY_PRIVATE, Notification.VISIBILITY_SECRET),
        )
        assertEquals("shown in full on the lock screen", Notification.VISIBILITY_PUBLIC, posted.visibility)
        assertEquals("no sound", null, channel.sound)
        assertFalse("no buzz", channel.shouldVibrate())
    }

    @Test
    fun anAlarmMoreThanAWeekAwaySaysItsDateNotOnlyItsWeekday() {
        val monday = LocalDate.of(2026, 10, 5)
        val eight = LocalTime.of(8, 0)
        val soon = DailyAlarm.oneOff("once-soon", "Dentist", monday.plusDays(4), eight)
        val nextWeek = DailyAlarm.oneOff("once-next", "Bank", monday.plusDays(7), eight)
        val far = DailyAlarm.oneOff("once-far", "Passport", monday.plusDays(18), eight)
        val alarms = listOf(soon, nextWeek, far)
        val states = listOf(4L, 7L, 18L).zip(alarms).associate { (days, alarm) ->
            alarm.id to DayState.Set(monday.plusDays(days), eight)
        }
        val now = ZonedDateTime.of(monday.atTime(7, 0), zone).toInstant()

        val lines = notifications.board(alarmBoard(alarms, states, now, zone))
            .extras.getCharSequence("android.bigText").toString().lines()

        assertTrue(lines[0], "Dentist · Fri ·" in lines[0])
        assertTrue(lines[1], "Bank · Mon 12 Oct ·" in lines[1])
        assertTrue(lines[2], "Passport · Fri 23 Oct ·" in lines[2])
    }

    @Test
    fun theBoardStaysUpWhenNothingIsLeftToday() {
        val monday = LocalDate.of(2026, 10, 5)
        val now = ZonedDateTime.of(monday.atTime(18, 0), zone).toInstant()

        val declined = mapOf(alarm.id to DayState.Done(monday, Outcome.DECLINED))
        val posted = pinned(alarmBoard(listOf(alarm), declined, now, zone))

        assertEquals("🚫 No alarm today", posted.extras.getString("android.title"))
        assertTrue(posted.extras.getCharSequence("android.bigText").toString().startsWith("17:30 Pick up time"))
    }

    @Test
    fun theRealBoardOfAnEveningIsNotTakenForTheBoardOfATest() {
        val monday = LocalDate.of(2026, 10, 5)
        val lateEvening = ZonedDateTime.of(monday.atTime(23, 59), zone).toInstant()
        val evening = alarmBoard(listOf(DailyAlarm.FRIDGE), emptyMap(), lateEvening, zone)
        val ofATest = alarmBoard(listOf(alarm), emptyMap(), lateEvening, zone)

        val posted = pinned(evening)

        assertEquals("🚫 No alarm today", posted.extras.getString("android.title"))
        assertEquals("they have one title", wordsOf(ofATest).first(), wordsOfThePostedBoard()?.first())
        assertNotEquals("and are told apart by the rest", wordsOf(ofATest), wordsOfThePostedBoard())
        val rows = pinned(ofATest).extras.getCharSequence("android.bigText").toString()
        assertTrue(rows, rows.startsWith("17:30 Pick up time"))
    }

    @Test
    fun withEveryAlarmOffTheBoardOffersToTurnThemOn() {
        val now = ZonedDateTime.of(LocalDate.of(2026, 10, 5).atTime(9, 0), zone).toInstant()

        val posted = pinned(alarmBoard(listOf(alarm.copy(enabled = false)), emptyMap(), now, zone))

        assertEquals("⚪ Alarms off", posted.extras.getString("android.title"))
        assertEquals(listOf("Turn on", "⚡ Quick alarm", "Open"), posted.actions.map { it.title.toString() })
        assertTrue("still pinned", posted.flags and Notification.FLAG_FOREGROUND_SERVICE != 0)
    }

    @Test
    fun withSeveralAlarmsOffTheBoardOpensThePageToChooseWhich() {
        val posted = boardWithTwoAlarmsOff()

        assertEquals(listOf("Choose alarms", "⚡ Quick alarm"), posted.actions.map { it.title.toString() })
        assertEquals("the button opens the alarms page", posted.contentIntent, posted.actions.first().actionIntent)
        assertTrue(posted.contentIntent.isActivity)
        assertEquals("Choose which to turn on", posted.extras.getCharSequence("android.bigText").toString())
    }

    private fun boardWithTwoAlarmsOff(): Notification {
        val now = ZonedDateTime.of(LocalDate.of(2026, 10, 5).atTime(9, 0), zone).toInstant()
        val off = listOf(alarm, DailyAlarm.FRIDGE).map { it.copy(enabled = false) }
        return pinned(alarmBoard(off, emptyMap(), now, zone))
    }

    @Test
    fun turnOnSwitchesOnTheAlarmItWasOfferedForAndNoOther() {
        val off = listOf(alarm, DailyAlarm.FRIDGE).map { it.copy(enabled = false) }
        val alarms = DailyAlarmController(InMemoryDailyAlarmStore(off), NoDailyAlarmPorts, zone = { zone })
        val tap = Intent(DailyAlarmReceiver.TURN_ON).putExtra(DailyAlarmReceiver.EXTRA_ID, alarm.id)

        DailyAlarmReceiver().handle(context, DailyAlarmReceiver.TURN_ON, tap, alarms)

        assertEquals(listOf(alarm.id), alarms.view.value.alarms.filter { it.enabled }.map { it.id })
    }

    @Test
    fun ringingGoesForegroundWithAFullScreenAlarmAndStops() {
        RingService.start(context, alarm.id, LocalTime.of(17, 30))
        val ringing = waitFor(DailyAlarmNotifications.RING_ID)
        assertNotNull("the ring service never posted its alarm", ringing)
        assertEquals(Notification.CATEGORY_ALARM, ringing!!.category)
        assertNotNull(ringing.fullScreenIntent)
        assertEquals(listOf("Snooze 5 min", "Dismiss"), ringing.actions.map { it.title.toString() })
        RingService.stop(context, alarm.id)
        assertEquals(null, waitFor(DailyAlarmNotifications.RING_ID, gone = true))
    }

    @Test
    fun aReminderKeepsQuietInATestRunUnlessTheTestAsksForIt() {
        val byItself = DailyAlarm.FRIDGE.copy(id = "by-itself")
        val askedFor = DailyAlarm.FRIDGE.copy(id = "asked-for")
        val noRing = { error("a reminder does not ring") }
        try {
            AndroidDailyAlarmPorts(context, interruption = noRing).remind(byItself, LocalTime.of(21, 0), nudge = 1)
            AndroidDailyAlarmPorts(context, underInstrumentation = { false }, interruption = noRing)
                .remind(askedFor, LocalTime.of(21, 0), nudge = 1)

            assertNotNull("asked for", waitFor(DailyAlarmNotifications.reminderKey(askedFor.id)))
            val quiet = DailyAlarmNotifications.reminderKey(byItself.id)
            assertTrue("by itself", manager.activeNotifications.none { it.id == quiet.id && it.tag == quiet.tag })
        } finally {
            notifications.hideReminder(byItself.id)
            notifications.hideReminder(askedFor.id)
        }
    }

    @Test
    fun aQuestionPutBackAfterAnUpdateLooksTheSameAndMakesNoSound() {
        val last = AlarmEffect.ShowQuestion(alarm.id, LocalTime.of(17, 30), alarm.choices, last = true)

        AndroidDailyAlarmPorts(context, interruption = { error("a question pauses nothing") }).putBack(alarm, last)

        val posted = waitFor(DailyAlarmNotifications.questionKey(alarm.id))!!
        assertEquals(listOf("Yes, 17:30", "Other time", "No"), posted.actions.map { it.title.toString() })
        assertNotNull("only a notification in a group can be told to keep quiet", posted.group)
        assertEquals(Notification.GROUP_ALERT_SUMMARY, posted.groupAlertBehavior)
    }

    @Test
    fun aQuestionWhoseTimeIsChangedSaysTheNewTimeInItsPlace() {
        val ports = AndroidDailyAlarmPorts(context, interruption = { error("a question pauses nothing") })
        val before = AlarmEffect.ShowQuestion(alarm.id, LocalTime.of(17, 30), alarm.choices, last = false)
        val key = DailyAlarmNotifications.questionKey(alarm.id)
        ports.showQuestion(alarm, before)
        assertNotNull(waitFor(key))

        ports.putBack(alarm, before.copy(defaultTime = LocalTime.of(16, 45), quietly = true))

        val said = waitUntilItSays(key, "Yes, 16:45")
        assertEquals(listOf("Yes, 16:45", "Other time", "No"), said)
    }

    @Test
    fun stoppingOneOfTwoRingsLeavesTheOtherRinging() {
        RingService.start(context, alarm.id, LocalTime.of(17, 30))
        assertNotNull(waitFor(DailyAlarmNotifications.RING_ID, titled = labelOf(alarm.id)))
        RingService.start(context, DailyAlarm.FRIDGE_ID, LocalTime.of(17, 30))
        assertNotNull(waitFor(DailyAlarmNotifications.RING_ID, titled = labelOf(DailyAlarm.FRIDGE_ID)))

        RingService.stop(context, DailyAlarm.FRIDGE_ID)

        val left = waitFor(DailyAlarmNotifications.RING_ID, titled = labelOf(alarm.id))
        assertEquals(labelOf(alarm.id), left?.extras?.getString("android.title"))
        assertEquals(setOf(alarm.id), RingService.sounding)
        RingService.stop(context, alarm.id)
        assertEquals(null, waitFor(DailyAlarmNotifications.RING_ID, gone = true))
    }

    @Test
    fun aRingCutOffByARebootRingsAgainFiveMinutesLater() {
        val afterReboot = AfterReboot(LocalTime.of(17, 35))

        afterReboot.boot()

        assertNotNull("nothing rang after the reboot", waitFor(DailyAlarmNotifications.RING_ID))
        assertEquals(setOf(alarm.id), RingService.sounding)
        assertTrue(afterReboot.state.toString(), afterReboot.state is DayState.Ringing)
        assertNotNull("a ringing alarm is checked again", afterReboot.nextWake)
    }

    @Test
    fun aRingCutOffByARebootIsMissedHalfAnHourLater() {
        val afterReboot = AfterReboot(LocalTime.of(18, 1))

        afterReboot.boot()

        assertEquals(DayState.Done(afterReboot.day, Outcome.MISSED), afterReboot.state)
        assertEquals(emptySet<String>(), RingService.sounding)
        assertEquals("the next morning's question", afterReboot.at(1, LocalTime.of(8, 0)), afterReboot.nextWake)
    }

    private inner class AfterReboot(private val time: LocalTime) {
        val day: LocalDate = LocalDate.of(2026, 10, 5)
        var nextWake: Instant? = null
        private val android = AndroidDailyAlarmPorts(context, underInstrumentation = { false }) {
            PlaybackInterruption(FakePlaybackController(), DailyAlarmController.TAG)
        }
        private val ports = object : DailyAlarmPorts by android {
            override fun schedule(alarmId: String, at: Instant?, ring: Boolean) {
                nextWake = at
            }
            override fun showBoard(board: AlarmBoard) = Unit
            override fun refreshBoardAt(at: Instant) = Unit
        }
        private val alarms = DailyAlarmController(
            InMemoryDailyAlarmStore(
                alarms = listOf(alarm),
                states = mapOf(alarm.id to DayState.Ringing(day, LocalTime.of(17, 30))),
            ),
            ports,
            clock = { at(0, time) },
            zone = { zone },
        )
        val state: DayState get() = alarms.view.value.state(alarm.id)

        fun at(daysLater: Long, time: LocalTime): Instant =
            day.plusDays(daysLater).atTime(time).atZone(zone).toInstant()

        fun boot() = DailyAlarmReceiver()
            .handle(context, Intent.ACTION_BOOT_COMPLETED, Intent(Intent.ACTION_BOOT_COMPLETED), alarms)
    }

    private fun labelOf(id: String): String =
        (context as TotumApplication).container.dailyAlarms.view.value.alarms.first { it.id == id }.label

    @Test
    fun theMorningQuestionKeepsTheScreenAwake() {
        ActivityScenario.launch<QuestionActivity>(Intent(context, QuestionActivity::class.java)).use { scenario ->
            InstrumentationRegistry.getInstrumentation().waitForIdleSync()
            scenario.onActivity { activity ->
                assertTrue("the question must not let the screen dim", activity.keepsScreenOn())
            }
        }
    }

    private fun waitUntilItSays(key: NoticeKey, yes: String): List<String>? {
        val deadline = System.currentTimeMillis() + WAIT_MS
        var said: List<String>?
        do {
            said = waitFor(key)?.actions?.map { it.title.toString() }
            if (said?.first() == yes) return said
            Thread.sleep(POLL_MS)
        } while (System.currentTimeMillis() < deadline)
        return said
    }

    private fun waitFor(key: NoticeKey, gone: Boolean = false) = waitFor(key.id, gone, null, key.tag)

    private fun waitFor(id: Int, gone: Boolean = false, titled: String? = null, tag: String? = null): Notification? {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            val found = manager.activeNotifications.firstOrNull { it.id == id && it.tag == tag }?.notification
                ?.takeIf { titled == null || it.extras.getString("android.title") == titled }
            if (gone && found == null) return null
            if (!gone && found != null) return found
            Thread.sleep(POLL_MS)
        }
        return manager.activeNotifications.firstOrNull { it.id == id && it.tag == tag }?.notification
    }

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 100L
        const val RESTORE_MS = 15_000L
        const val RESTORE_POLL_MS = 300L
        const val STEADY_POLLS = 4
    }
}
