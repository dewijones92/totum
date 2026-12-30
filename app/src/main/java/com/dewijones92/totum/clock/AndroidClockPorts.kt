package com.dewijones92.totum.clock

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.dewijones92.totum.reminders.kit.ExactAlarm

class AndroidClockPorts(private val context: Context, private val others: (TimerNews) -> Unit) : ClockPorts {
    private val boot by lazy { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0) }
    private val alarm = ExactAlarm(context, ClockController.TAG, "clock")
    private val notifications = ClockNotifications(context)

    override fun now(): Reading = Reading(boot, SystemClock.elapsedRealtime(), System.currentTimeMillis())

    override fun lookAgainAt(elapsedMs: Long?) =
        alarm.scheduleElapsed(elapsedMs, ClockReceiver.pending(context, ClockReceiver.LOOK))

    override fun show(scene: ClockScene) = notifications.reconcile(scene)

    override fun sound(): Boolean = TimerEndService.start(context)

    override fun hush() = TimerEndService.stop(context)

    override fun softSign(timerId: String) = TimerEndService.sign(context, timerId)

    override fun tellOthers(news: TimerNews) = others(news)
}
