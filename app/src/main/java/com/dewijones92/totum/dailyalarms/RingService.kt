package com.dewijones92.totum.dailyalarms

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.reminders.Waveforms
import com.dewijones92.totum.reminders.kit.AlarmTone
import com.dewijones92.totum.reminders.kit.AlarmVoice
import com.dewijones92.totum.reminders.kit.Buzzer
import com.dewijones92.totum.reminders.kit.ForegroundKind
import com.dewijones92.totum.reminders.kit.OverAPin
import com.dewijones92.totum.reminders.kit.Utterance
import com.dewijones92.totum.reminders.kit.startForegroundTyped
import java.time.LocalTime

class RingService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val tag = DailyAlarmController.TAG
    private val tone by lazy { AlarmTone(this, tag) }
    private val voice by lazy { AlarmVoice(this, tag) }
    private val buzzer by lazy { Buzzer(this, tag) }
    private var line: String? = null
    private var silenced = true
    private val speakAgain = object : Runnable {
        override fun run() {
            line?.let { if (!voice.busy) voice.say(Utterance.Speech(it)) }
            handler.postDelayed(this, SPEAK_EVERY_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra(EXTRA_ID)
        val time = intent?.getStringExtra(EXTRA_TIME)?.let(LocalTime::parse)
        when {
            intent?.action == ACTION_STOP || id == null || time == null -> carryOnWithout(id, startId)
            !sound(id, time) -> {
                ringers.remove(id)
                carryOnWithout(id, startId)
            }
        }
        return START_NOT_STICKY
    }

    private fun sound(id: String, time: LocalTime): Boolean {
        val container = (application as TotumApplication).container
        val alarm = container.dailyAlarms.view.value.alarms.firstOrNull { it.id == id } ?: return false
        silenced = false
        val notification = DailyAlarmNotifications(this).ring(alarm, time)
        val foreground = runCatching {
            startForegroundTyped(
                DailyAlarmNotifications.RING_ID,
                notification,
                ForegroundKind.SYSTEM_EXEMPTED,
                tag,
            )
        }.onFailure {
            Diag.warn(
                tag,
                "dewidebug dailyalarm ring could not go foreground; ringing anyway",
                it
            )
        }.isSuccess
        Diag.log(
            tag,
            "dewidebug dailyalarm ring start ${alarm.id} at $time foreground=$foreground all=$sounding"
        )
        tone.start()
        buzzer.buzz("dailyalarm ${alarm.id}", RING_WAVEFORM, repeatFrom = 0)
        line = spokenLine(alarm.label, time)
        handler.removeCallbacks(speakAgain)
        handler.postDelayed(speakAgain, FIRST_SPEAK_MS)
        openTheScreen(alarm.id)
        return true
    }

    private fun openTheScreen(id: String) {
        val screen = RingActivity.intent(this, id)
        val alarms = (application as TotumApplication).container.dailyAlarms
        Diag.log(tag, "dewidebug dailyalarm $id sounds; opening its ring screen, pinned=${OverAPin.pinned(this)}")
        if (OverAPin.open(this, RING_SCREEN, tag, screen) { alarms.ringingNow }) return
        runCatching { startActivity(screen) }
            .onFailure {
                Diag.log(
                    tag,
                    "dewidebug dailyalarm ring screen not started directly (${it.message}); full-screen intent instead"
                )
            }
    }

    private fun carryOnWithout(id: String?, startId: Int) {
        voice.stop()
        var next = ringers.latest()
        while (next != null && !sound(next.alarmId, next.time)) {
            ringers.remove(next.alarmId)
            next = ringers.latest()
        }
        if (next == null) {
            silence(startId)
        } else {
            Diag.log(tag, "dewidebug dailyalarm ring stopped for $id; still ringing ${next.alarmId}")
        }
    }

    private fun silence(startId: Int) {
        silenced = true
        OverAPin.over(RING_SCREEN)
        handler.removeCallbacks(speakAgain)
        line = null
        tone.stop()
        voice.stop()
        buzzer.stop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
        Diag.log(tag, "dewidebug dailyalarm ring stopped")
    }

    override fun onDestroy() {
        if (!silenced) {
            Diag.warn(tag, "dewidebug dailyalarm ring service destroyed while ringing $sounding; the next check rings")
            ringers.clear()
        }
        handler.removeCallbacks(speakAgain)
        tone.stop()
        voice.shutdown()
        buzzer.stop()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_STOP = "com.dewijones92.totum.dailyalarms.STOP_RING"
        private const val RING_SCREEN = "ringScreen"
        private const val EXTRA_ID = "dailyalarm.id"
        private const val EXTRA_TIME = "dailyalarm.time"
        private const val FIRST_SPEAK_MS = 1_500L
        private const val SPEAK_EVERY_MS = 9_000L
        private val RING_WAVEFORM = Waveforms.once(longArrayOf(800, 400, 800, 1_200))
        private val ringers = Ringers()

        val sounding: Set<String> get() = ringers.ids

        fun start(context: Context, alarmId: String, time: LocalTime) {
            val intent = Intent(context, RingService::class.java)
                .putExtra(EXTRA_ID, alarmId)
                .putExtra(EXTRA_TIME, time.toString())
            ringers.add(alarmId, time)
            runCatching { context.startForegroundService(intent) }
                .onFailure {
                    ringers.remove(alarmId)
                    Diag.warn(DailyAlarmController.TAG, "dewidebug dailyalarm ring service refused $alarmId", it)
                }
        }

        fun stop(context: Context, alarmId: String) {
            ringers.remove(alarmId)
            val intent = Intent(context, RingService::class.java).setAction(ACTION_STOP).putExtra(EXTRA_ID, alarmId)
            runCatching { context.startService(intent) }
                .onFailure { Diag.warn(DailyAlarmController.TAG, "dewidebug dailyalarm ring service stop failed", it) }
        }
    }
}
