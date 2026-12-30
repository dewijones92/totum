package com.dewijones92.totum.clock

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.notifications.NoticeKey
import com.dewijones92.totum.notifications.NoticeKind

class ClockReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val clock = (context.applicationContext as TotumApplication).container.clock
        val action = intent.action.orEmpty()
        val id = intent.getStringExtra(EXTRA_ID)
        when (action) {
            LOOK -> clock.tell(ClockEvent.Look, "the alarm")
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            -> clock.tell(ClockEvent.Look, "system:$action")
            else -> {
                val event = id?.let { eventFor(action, it) }
                if (event == null) {
                    Diag.warn(ClockController.TAG, "dewidebug clock receiver ignored action=$action id=$id")
                } else {
                    clock.tell(event, "notification")
                }
            }
        }
    }

    private fun eventFor(action: String, id: String): ClockEvent? = when (action) {
        PAUSE -> ClockEvent.Timer(id, TimerAsk.Pause)
        GO_ON -> ClockEvent.Timer(id, TimerAsk.GoOn)
        ADD -> ClockEvent.Timer(id, TimerAsk.Add())
        DONE -> ClockEvent.Remove(id)
        else -> null
    }

    companion object {
        const val LOOK = "com.dewijones92.totum.clock.LOOK"
        const val PAUSE = "com.dewijones92.totum.clock.PAUSE"
        const val GO_ON = "com.dewijones92.totum.clock.GO_ON"
        const val ADD = "com.dewijones92.totum.clock.ADD"
        const val DONE = "com.dewijones92.totum.clock.DONE"
        const val EXTRA_ID = "clock.timer"
        private const val ANY = "any"

        fun pending(context: Context, action: String, timerId: String? = null): PendingIntent {
            val key = NoticeKey(NoticeKind.TIMER_ACTION, "$action ${timerId ?: ANY}")
            val intent = Intent(context, ClockReceiver::class.java).setAction(action).putExtra(EXTRA_ID, timerId)
            return PendingIntent.getBroadcast(
                context,
                key.kind.code,
                key.identify(intent),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
