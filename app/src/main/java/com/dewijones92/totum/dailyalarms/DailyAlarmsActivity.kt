package com.dewijones92.totum.dailyalarms

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.parts.PartOnScreen
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.theme.TotumTheme

class DailyAlarmsActivity : ComponentActivity() {
    private val newAlarmAsks = mutableIntStateOf(0)
    private val newAlarmStart = mutableStateOf(NewAlarmStart())

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Diag.log(DailyAlarmController.TAG, "dewidebug dailyalarm page asked again action=${intent.action}")
        if (intent.action != ACTION_NEW_ALARM) return
        newAlarmStart.value = NewAlarmStart.from(intent)
        newAlarmAsks.intValue++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as TotumApplication).container
        val startWithNewAlarm = savedInstanceState == null && intent?.action == ACTION_NEW_ALARM
        if (startWithNewAlarm) newAlarmStart.value = NewAlarmStart.from(intent)
        Diag.log(
            DailyAlarmController.TAG,
            "dewidebug dailyalarm page opened action=${intent?.action} newAlarm=$startWithNewAlarm"
        )
        setContent {
            TotumTheme {
                PartOnScreen(TotumPart.ALARMS) {
                    DailyAlarmsScreen(
                        container.dailyAlarms,
                        onBack = ::finish,
                        modifier = Modifier.safeDrawingPadding(),
                        startWithNewAlarm = startWithNewAlarm,
                        newAlarmAsks = newAlarmAsks.intValue,
                        newAlarmStart = newAlarmStart.value,
                        teller = container.teller,
                    )
                }
            }
        }
    }

    companion object {
        const val ACTION_NEW_ALARM = "com.dewijones92.totum.NEW_ALARM"

        fun intent(context: Context): Intent =
            Intent(context, DailyAlarmsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        internal fun newAlarm(context: Context, start: NewAlarmStart): Intent = start.into(newAlarm(context))

        fun newAlarm(context: Context): Intent = intent(context).setAction(ACTION_NEW_ALARM)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
