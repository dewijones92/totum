package com.dewijones92.totum.dailyalarms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.notifications.NoticeKey
import com.dewijones92.totum.notifications.NoticeKind
import com.dewijones92.totum.reminders.kit.ChoiceChips
import com.dewijones92.totum.reminders.kit.KeepScreenAwake
import com.dewijones92.totum.reminders.kit.TimePickDialog
import com.dewijones92.totum.reminders.kit.showOverLockScreen
import com.dewijones92.totum.reminders.timeChoices
import com.dewijones92.totum.tell.teller
import com.dewijones92.totum.theme.LocalLaurel
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.growingPill
import java.time.LocalDateTime
import java.time.LocalTime

class QuestionActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showOverLockScreen()
        val alarms = (application as TotumApplication).container.dailyAlarms
        val id = intent.getStringExtra(EXTRA_ID) ?: DailyAlarmController.PICKUP_ID
        val alarm = alarms.view.value.alarms.firstOrNull { it.id == id } ?: return finish()
        Diag.log(DailyAlarmController.TAG, "dewidebug dailyalarm question screen opened for $id")
        setContent {
            TotumTheme(darkTheme = false) {
                KeepScreenAwake("dailyalarm question screen")
                val now by rememberAlarmNow(alarms)
                val gone = stringResource(R.string.dailyalarm_set_today_gone)
                QuestionScreen(
                    alarm = alarm,
                    now = now,
                    onAnswer = { time ->
                        if (alarms.answer(id, time, "question screen")) {
                            finish()
                        } else {
                            teller.failed(gone, DailyAlarmController.TAG)
                        }
                    },
                    onDecline = {
                        alarms.dispatch(id, AlarmEvent.Decline, "question screen")
                        finish()
                    },
                )
            }
        }
    }

    companion object {
        private const val EXTRA_ID = "dailyalarm.id"

        fun pending(context: Context, alarmId: String): PendingIntent {
            val key = NoticeKey(NoticeKind.ALARM_QUESTION, alarmId)
            return PendingIntent.getActivity(
                context,
                key.kind.code,
                key.identify(
                    Intent(context, QuestionActivity::class.java)
                        .putExtra(EXTRA_ID, alarmId)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                ),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}

@Composable
fun QuestionScreen(alarm: DailyAlarm, now: LocalDateTime, onAnswer: (LocalTime) -> Unit, onDecline: () -> Unit) {
    var chosen by remember(now.toLocalDate()) { mutableStateOf(alarm.timeOn(now.dayOfWeek)) }
    val inTime = chosen.isStillToCome(now)
    var picking by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        ) {
            QuestionHeading(alarm.label)
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.dailyalarm_question_screen), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(20.dp))
            ChoiceChips(
                stringResource(R.string.dailyalarm_choices),
                timeChoices(alarm.choices, chosen),
                chosen,
                "dailyalarm-time",
                { DailyAlarmNotifications.hhmm(it) },
                enabled = { it.isStillToCome(now) },
            ) { chosen = it }
            if (!inTime) {
                Text(
                    stringResource(R.string.dailyalarm_set_today_gone),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("dailyalarm-gone"),
                )
            }
            TextButton(onClick = { picking = true }, modifier = Modifier.testTag("dailyalarm-pick")) {
                Text(stringResource(R.string.dailyalarm_any_time))
            }
            Spacer(Modifier.height(20.dp))
            Button(
                onClick = { onAnswer(chosen) },
                enabled = inTime,
                shape = growingPill(YES_HEIGHT),
                modifier = Modifier.fillMaxWidth().heightIn(min = YES_HEIGHT).testTag("dailyalarm-yes")
            ) {
                Text(
                    stringResource(R.string.dailyalarm_yes_at, DailyAlarmNotifications.hhmm(chosen)),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onDecline,
                shape = growingPill(NO_HEIGHT),
                modifier = Modifier.fillMaxWidth().heightIn(min = NO_HEIGHT).testTag("dailyalarm-no")
            ) {
                Text(stringResource(R.string.dailyalarm_no_today))
            }
        }
    }
    if (picking) {
        TimePickDialog(
            stringResource(R.string.dailyalarm_any_time),
            chosen,
            {
                chosen = it
                picking = false
            }
        ) { picking = false }
    }
}

@Composable
private fun QuestionHeading(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.displayMedium,
        fontWeight = FontWeight.Black,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
    )
    HorizontalDivider(
        thickness = 4.dp,
        color = LocalLaurel.current.accent,
        modifier = Modifier.width(96.dp).padding(vertical = 8.dp),
    )
}

private val YES_HEIGHT = 72.dp
private val NO_HEIGHT = 56.dp
