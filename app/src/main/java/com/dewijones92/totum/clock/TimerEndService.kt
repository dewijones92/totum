package com.dewijones92.totum.clock

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.reminders.Waveforms
import com.dewijones92.totum.reminders.kit.AlarmFocus
import com.dewijones92.totum.reminders.kit.AlarmVoice
import com.dewijones92.totum.reminders.kit.Buzzer
import com.dewijones92.totum.reminders.kit.ForegroundKind
import com.dewijones92.totum.reminders.kit.SoundRoom
import com.dewijones92.totum.reminders.kit.Utterance
import com.dewijones92.totum.reminders.kit.startForegroundTyped

class TimerEndService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val container by lazy { (application as TotumApplication).container }
    private val room by lazy { LoweredPlayback(container.playbackController, AlarmFocus(this, TAG)) }
    private val voice by lazy { AlarmVoice(this, TAG, SoundRoom.Taken) }
    private val buzzer by lazy { Buzzer(this, TAG) }
    private val awake by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "totum:timer-end")
            .apply { setReferenceCounted(false) }
    }
    private var until = 0L
    private var strikes = 0
    private val signIsOver = Runnable {
        Diag.log(TAG, "dewidebug clock soft sign over")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }
    private val strike = object : Runnable {
        override fun run() {
            if (SystemClock.elapsedRealtime() >= until) {
                container.clock.quietAll("the end sound has lasted as long as was chosen, after $strikes strikes")
                return
            }
            strikes++
            voice.say(Utterance.Clip(R.raw.clock_time_is_up, "time is up"))
            buzzer.buzz("a timer's end", GENTLE)
            handler.postDelayed(this, STRIKE_EVERY_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val clock = container.clock
        val ids = clock.sounding.value
        val timers = clock.view.value.timers.filter { it.id in ids }
        if (intent?.action == ACTION_SIGN && timers.isEmpty()) {
            soundASign(clock.view.value.timer(intent.getStringExtra(EXTRA_ID).orEmpty()))
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_STOP) {
            goForeground(
                ClockNotifications(this).sounding(timers, clock.padlock.locked.value, clock.bigViewInFront),
            )
        }
        if (timers.isEmpty()) {
            Diag.log(TAG, "dewidebug clock end sound: nothing left to sound for ($ids), after $strikes strikes")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        } else {
            soundFor(timers, clock.view.value.choices.endSoundSeconds)
        }
        return START_NOT_STICKY
    }

    private fun soundASign(timer: ClockTimer?) {
        goForeground(ClockNotifications(this).wentOn(timer))
        awake.acquire(SIGN_LASTS_MS)
        room.take()
        voice.say(Utterance.Clip(R.raw.clock_sign, "a sign that a timer goes on"), SIGN_VOLUME_PERCENT)
        handler.postDelayed(signIsOver, SIGN_LASTS_MS)
        Diag.log(TAG, "dewidebug clock soft sign: ${timer?.id} goes on by itself")
    }

    private fun goForeground(notification: Notification) {
        runCatching {
            startForegroundTyped(
                ClockNotifications.SOUNDING_ID,
                notification,
                ForegroundKind.SYSTEM_EXEMPTED,
                TAG,
            )
        }.onFailure { Diag.warn(TAG, "dewidebug clock end sound could not go foreground; sounding anyway", it) }
    }

    private fun soundFor(timers: List<ClockTimer>, seconds: Int) {
        val lastsMs = seconds * TimerLengths.SECOND_MS
        until = SystemClock.elapsedRealtime() + lastsMs
        awake.acquire(lastsMs + STRIKE_EVERY_MS)
        room.take()
        handler.removeCallbacks(signIsOver)
        handler.removeCallbacks(strike)
        handler.post(strike)
        Diag.log(TAG, "dewidebug clock end sound for ${timers.map { it.id }}: $seconds s, one sound for all of them")
    }

    override fun onDestroy() {
        handler.removeCallbacks(signIsOver)
        handler.removeCallbacks(strike)
        voice.shutdown()
        buzzer.stop()
        room.giveBack()
        if (awake.isHeld) awake.release()
        Diag.log(TAG, "dewidebug clock end sound over after $strikes strikes")
        super.onDestroy()
    }

    companion object {
        private const val TAG = ClockController.TAG
        private const val ACTION_STOP = "com.dewijones92.totum.clock.STOP_SOUND"
        private const val ACTION_SIGN = "com.dewijones92.totum.clock.SOFT_SIGN"
        private const val EXTRA_ID = "clock.timer"
        private const val SIGN_LASTS_MS = 4_000L
        private const val STRIKE_EVERY_MS = 5_000L
        private val GENTLE = Waveforms.once(longArrayOf(200, 150, 200))

        fun start(context: Context): Boolean =
            runCatching { context.startForegroundService(Intent(context, TimerEndService::class.java)) }
                .onFailure { Diag.warn(TAG, "dewidebug clock end sound refused by Android", it) }
                .isSuccess

        fun sign(context: Context, timerId: String) {
            val intent = Intent(context, TimerEndService::class.java).setAction(ACTION_SIGN).putExtra(EXTRA_ID, timerId)
            runCatching { context.startForegroundService(intent) }
                .onFailure { Diag.warn(TAG, "dewidebug clock soft sign refused by Android", it) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, TimerEndService::class.java).setAction(ACTION_STOP)
            runCatching { context.startService(intent) }
                .onFailure { Diag.warn(TAG, "dewidebug clock end sound could not be stopped", it) }
        }
    }
}
