package com.dewijones92.totum.dailyalarms

import android.content.Context
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.diagnostics.runningUnderInstrumentation
import com.dewijones92.totum.playback.PlaybackInterruption
import com.dewijones92.totum.reminders.kit.ExactAlarm
import java.time.Instant
import java.time.LocalTime

class AndroidDailyAlarmPorts(
    private val context: Context,
    private val underInstrumentation: () -> Boolean = ::runningUnderInstrumentation,
    private val interruption: () -> PlaybackInterruption,
) : DailyAlarmPorts {
    private val notifications = DailyAlarmNotifications(context)
    private val alarms = mutableMapOf<String, ExactAlarm>()
    private val boardRefresh = ExactAlarm(context, DailyAlarmController.TAG, "dailyalarm board refresh")

    override fun schedule(alarmId: String, at: Instant?, ring: Boolean) {
        val alarm = alarms.getOrPut(alarmId) { ExactAlarm(context, DailyAlarmController.TAG, "dailyalarm $alarmId") }
        val fire = DailyAlarmReceiver.pending(context, DailyAlarmReceiver.TICK, alarmId)
        if (ring) {
            alarm.scheduleAlarmClock(
                at,
                fire,
                RingActivity.pending(context, alarmId)
            )
        } else {
            alarm.schedule(at, fire)
        }
    }

    override fun showQuestion(alarm: DailyAlarm, question: AlarmEffect.ShowQuestion) =
        notifications.showQuestion(alarm, question.defaultTime, question.last)

    override fun hideQuestion(alarmId: String) = notifications.hideQuestion(alarmId)

    override fun showBoard(board: AlarmBoard) = AlarmBoardService.reconcile(context, board)

    override fun refreshBoardAt(at: Instant) = boardRefresh.schedule(
        at,
        DailyAlarmReceiver.pending(context, DailyAlarmReceiver.TICK, DailyAlarmReceiver.BOARD),
    )

    override fun ring(alarm: DailyAlarm, time: LocalTime) {
        if (keptQuiet(alarm)) return
        interruption().interrupt()
        RingService.start(context, alarm.id, time)
    }

    override fun remind(alarm: DailyAlarm, time: LocalTime, nudge: Int) {
        if (!keptQuiet(alarm)) notifications.remind(alarm, time, nudge)
    }

    override fun putBack(alarm: DailyAlarm, shown: AlarmEffect.Notice) {
        when (shown) {
            is AlarmEffect.ShowQuestion ->
                notifications.showQuestion(alarm, shown.defaultTime, shown.last, quietly = true)
            is AlarmEffect.Remind ->
                if (!keptQuiet(alarm)) notifications.remind(alarm, shown.time, shown.nudge, quietly = true)
        }
    }

    /** The fridge reminder is on by default, and its sound pauses whatever a test is playing at 21:00. */
    private fun keptQuiet(alarm: DailyAlarm): Boolean = underInstrumentation().also { quiet ->
        if (quiet) Diag.log(DailyAlarmController.TAG, "dewidebug dailyalarm ${alarm.id} kept quiet: a test run")
    }

    override fun stopReminding(alarmId: String) = notifications.hideReminder(alarmId)

    override fun stopRinging(alarmId: String) {
        RingService.stop(context, alarmId)
        val others = RingService.sounding
        if (others.isEmpty()) {
            interruption().release()
        } else {
            Diag.log(DailyAlarmController.TAG, "dewidebug dailyalarm $alarmId stopped; $others still ringing")
        }
    }

    override fun isSounding(alarmId: String): Boolean = alarmId in RingService.sounding
}
