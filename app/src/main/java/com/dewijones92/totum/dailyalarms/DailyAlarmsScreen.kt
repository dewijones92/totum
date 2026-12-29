package com.dewijones92.totum.dailyalarms

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.reminders.kit.KeepScreenAwake
import com.dewijones92.totum.tell.Teller
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.MessagesHereOutsideTheShell
import com.dewijones92.totum.ui.common.rememberRemoveWithUndo
import com.dewijones92.totum.ui.settings.NavRow
import com.dewijones92.totum.workapps.WorkAppsQuietActivity

@Composable
fun DailyAlarmsScreen(
    alarms: DailyAlarmController,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    startWithNewAlarm: Boolean = false,
    newAlarmAsks: Int = 0,
    newAlarmStart: NewAlarmStart = NewAlarmStart(),
    teller: Teller? = null,
) = MessagesHereOutsideTheShell(teller, modifier.fillMaxSize()) {
    AlarmsPage(alarms, onBack, startWithNewAlarm, newAlarmAsks, newAlarmStart)
}

@Composable
private fun AlarmsPage(
    alarms: DailyAlarmController,
    onBack: () -> Unit,
    startWithNewAlarm: Boolean,
    newAlarmAsks: Int,
    newAlarmStart: NewAlarmStart,
) {
    KeepScreenAwake("dailyalarm settings")
    val context = LocalContext.current
    val view by alarms.view.collectAsStateWithLifecycle()
    val now by rememberAlarmNow(alarms)
    val delete = rememberDeleteWithUndo(alarms)
    var adding by rememberSaveable { mutableStateOf(startWithNewAlarm) }
    LaunchedEffect(newAlarmAsks) { if (newAlarmAsks > 0) adding = true }
    var start by remember(newAlarmAsks, newAlarmStart) { mutableStateOf(newAlarmStart) }
    if (adding) {
        NewAlarmSheet(alarms, view.recentTitles, start) {
            adding = false
            start = NewAlarmStart()
        }
    }
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(bottom = 80.dp)) {
            BackHeader(
                stringResource(R.string.alarms_tile),
                onBack,
                scrollsAway = false
            ) { NewAlarmButton { adding = true } }
            OneOffSection(view, alarms, now)
            Text(
                stringResource(R.string.dailyalarm_name),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
            )
            Text(
                stringResource(R.string.dailyalarm_intro),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            view.daily.forEach { alarm ->
                val state = view.state(alarm.id)
                val next = remember(alarm, state, now) { alarms.nextRing(alarm, state) }
                AlarmCard(alarm, state, next, alarms, now) { delete(alarm) }
            }
            NavRow(stringResource(R.string.work_apps_open_row)) {
                context.startActivity(WorkAppsQuietActivity.intent(context, "alarms page"))
            }
        }
    }
}

@Composable
private fun rememberDeleteWithUndo(alarms: DailyAlarmController): (DailyAlarm) -> Unit {
    val resources = LocalResources.current
    return rememberRemoveWithUndo(
        offers = LocalSnackbarOffers.current,
        undoLabel = resources.getString(R.string.dailyalarm_undo),
        tag = DailyAlarmController.TAG,
        duration = SnackbarDuration.Long,
        removedMessage = { removed: DailyAlarm -> resources.getString(R.string.dailyalarm_deleted, removed.label) },
        remove = { alarm: DailyAlarm -> alarms.remove(alarm.id, "page") },
        restore = { alarms.restore(it, "undo") },
    )
}
