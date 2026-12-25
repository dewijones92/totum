package com.dewijones92.totum.dailyalarms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.notifications.NoticeKey
import com.dewijones92.totum.notifications.NoticeKind
import com.dewijones92.totum.reminders.kit.FirstTouches
import com.dewijones92.totum.reminders.kit.KeepScreenAwake
import com.dewijones92.totum.reminders.kit.OverAPin
import com.dewijones92.totum.reminders.kit.showOverLockScreen
import com.dewijones92.totum.theme.TotumTheme

class RingActivity : ComponentActivity() {
    private var asked by mutableStateOf(DailyAlarmController.PICKUP_ID)
    private val firstTouches = FirstTouches()
    private var inside = false

    override fun onResume() {
        super.onResume()
        firstTouches.shown()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        inside && firstTouches.drops(event.actionMasked) || super.dispatchTouchEvent(event)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showAlarmOf(intent)
    }

    private fun showAlarmOf(intent: Intent) {
        intent.getStringExtra(EXTRA_ID)?.let { asked = it }
        Diag.log(DailyAlarmController.TAG, "dewidebug dailyalarm ring screen shown for $asked")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        val alarms = (application as TotumApplication).container.dailyAlarms
        inside = OverAPin.openedInside(this)
        val from = if (inside) "ring screen inside the pinned task" else "ring screen"
        showAlarmOf(intent)
        setContent {
            BackHandler(enabled = inside) {
                Diag.log(DailyAlarmController.TAG, "dewidebug dailyalarm back pressed over the pinned app; ignored")
            }
            TotumTheme(darkTheme = false) {
                KeepScreenAwake("dailyalarm ring screen")
                val view by alarms.view.collectAsStateWithLifecycle()
                val alarm = view.ringingAlarm(asked)
                LaunchedEffect(alarm?.id) { if (alarm == null) finish() }
                val ringing = alarm?.let { view.state(it.id) as? DayState.Ringing }
                if (alarm != null && ringing != null) {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxSize()) {
                        RingPage(DailyAlarmNotifications.hhmm(ringing.time), alarm.label) {
                            Button(
                                onClick = { alarms.dispatch(alarm.id, AlarmEvent.Dismiss, from) },
                                modifier = Modifier.fillMaxWidth().height(96.dp).testTag("dailyalarm-dismiss"),
                            ) {
                                Text(
                                    stringResource(R.string.dailyalarm_dismiss),
                                    style = MaterialTheme.typography.headlineSmall
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            OutlinedButton(
                                onClick = { alarms.dispatch(alarm.id, AlarmEvent.Snooze, from) },
                                modifier = Modifier.fillMaxWidth().height(64.dp).testTag("dailyalarm-snooze"),
                            ) { Text(stringResource(R.string.dailyalarm_snooze, alarm.snoozeMinutes)) }
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val EXTRA_ID = "dailyalarm.id"

        fun intent(context: Context, alarmId: String): Intent = Intent(context, RingActivity::class.java)
            .putExtra(EXTRA_ID, alarmId)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

        fun pending(context: Context, alarmId: String): PendingIntent {
            val key = NoticeKey(NoticeKind.ALARM_RING, alarmId)
            return PendingIntent.getActivity(
                context,
                key.kind.code,
                key.identify(intent(context, alarmId)),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
