package com.dewijones92.totum.ui.settings

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.jobs.agoText
import com.dewijones92.totum.labels.LabelsProgress
import com.dewijones92.totum.labels.LabelsWait
import com.dewijones92.totum.labels.LabelsWhileCharging
import com.dewijones92.totum.labels.Power
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.ui.common.LocalNow
import kotlinx.coroutines.flow.flowOf

@Composable
internal fun LabelsSettings(settings: AppPreferences.Settings, prefs: AppPreferences, labels: LabelsWhileCharging?) {
    AnchoredRow(SettingsRow.ASK_WHO_TALKS) {
        SwitchRow(
            label = stringResource(R.string.settings_ask_who_talks),
            summary = stringResource(R.string.settings_ask_who_talks_summary),
            checked = settings.askWhoTalks,
            onCheckedChange = prefs::setAskWhoTalks,
        )
    }
    val progress by remember(labels) { labels?.progress() ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    val context = LocalContext.current
    val power = remember(progress, LocalNow.current) { powerOf(context) }
    LabelsWhileChargingRow(settings.labelsWhileCharging, progress, power, prefs::setLabelsWhileCharging)
}

@Composable
internal fun LabelsWhileChargingRow(
    on: Boolean,
    progress: LabelsProgress?,
    power: Power,
    onChange: (Boolean) -> Unit,
) {
    val lines = listOfNotNull(
        stringResource(R.string.settings_labels_charging_summary),
        progress?.let { stringResource(R.string.settings_labels_read, it.read, it.of) },
        progress?.takeIf { on }?.let { stringResource(it.waitsFor(power).words) },
        progress?.lastNight?.let { night ->
            val ago = LocalContext.current.agoText(night.at, LocalNow.current.toEpochMilli())
            stringResource(
                R.string.settings_labels_last,
                ago,
                night.descriptions,
                night.transcripts,
                night.labelled,
            )
        },
    )
    AnchoredRow(SettingsRow.LABELS_WHILE_CHARGING) {
        SwitchRow(
            label = stringResource(R.string.settings_labels_charging),
            summary = lines.joinToString("\n"),
            checked = on,
            onCheckedChange = onChange,
        )
    }
}

@get:StringRes
private val LabelsWait.words: Int
    get() = when (this) {
        LabelsWait.NOTHING -> R.string.settings_labels_waits_nothing
        LabelsWait.YOUTUBE -> R.string.settings_labels_waits_youtube
        LabelsWait.TOMORROW -> R.string.settings_labels_waits_tomorrow
        LabelsWait.WIFI -> R.string.settings_labels_waits_wifi
        LabelsWait.CHARGER -> R.string.settings_labels_waits_charger
        LabelsWait.BATTERY -> R.string.settings_labels_waits_battery
        LabelsWait.TOTUM_IS_OPEN -> R.string.settings_labels_waits_you
    }

private fun powerOf(context: Context): Power {
    val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    return Power(
        plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0,
        low = battery?.getBooleanExtra(BatteryManager.EXTRA_BATTERY_LOW, false) == true,
    )
}
