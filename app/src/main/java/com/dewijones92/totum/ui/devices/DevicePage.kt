package com.dewijones92.totum.ui.devices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.DeviceLabels
import com.dewijones92.totum.data.home.DeviceMark
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.ui.common.BackHeader
import com.dewijones92.totum.ui.devices.MyDevicesViewModel.About
import com.dewijones92.totum.ui.devices.MyDevicesViewModel.Facts

/** Everything about one device: what it told, what somebody wrote about it, and the way to end its sign-in. */
@Composable
internal fun DevicePage(
    device: SignedInDevice,
    about: About,
    latest: AppVersion?,
    /** Why it is still signed in, after a sign-out that failed. */
    stayed: String?,
    /** Its sign-out was asked for, and the server has not answered yet. */
    going: Boolean,
    onBack: () -> Unit,
    onSignOut: () -> Unit,
    onRename: () -> Unit,
    onMark: (DeviceMark) -> Unit,
    more: @Composable () -> Unit = {},
) {
    val known = about.known[device.id]
    val mark = about.marks[device.id]
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.imePadding().verticalScroll(rememberScrollState())) {
            BackHeader(titleOf(device, mark), onBack, scrollsAway = false)
            if (device.isThisOne) Line(stringResource(R.string.devices_this_one))
            if (!mark?.label.isNullOrBlank()) {
                Line(stringResource(R.string.devices_sent_name, sentName(device)))
            }
            SectionTitle(stringResource(R.string.devices_facts))
            allFacts(device, known, latest, about.known.values).forEach { Line(it) }
            Line(stringResource(R.string.devices_internet_address))
            WhyNoFacts(about, hasFacts = known != null)
            more()
            MarkEditor(mark ?: DeviceMark(), onMark)
            stayed?.let { Line(it, Modifier.testTag(STAYED_TAG)) }
            if (going) Line(stringResource(R.string.devices_signing_out))
            OutlinedButton(
                onClick = if (device.isThisOne) onRename else onSignOut,
                enabled = !going,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp).testTag(PAGE_ACTION_TAG),
            ) {
                Text(stringResource(if (device.isThisOne) R.string.devices_change_name else R.string.devices_sign_out))
            }
        }
    }
}

@Composable
internal fun WhyNoFacts(about: About, hasFacts: Boolean) {
    when (about.facts) {
        Facts.ASKING -> Line(stringResource(R.string.devices_facts_asking))
        Facts.PI_TOO_OLD -> Line(stringResource(R.string.devices_facts_too_old))
        Facts.NOT_NOW -> Line(stringResource(R.string.devices_facts_not_now))
        Facts.HERE -> if (!hasFacts) Line(stringResource(R.string.devices_facts_none))
    }
}

@Composable
private fun MarkEditor(now: DeviceMark, onSave: (DeviceMark) -> Unit) {
    var label by rememberSaveable(now.label) { mutableStateOf(now.label) }
    var emoji by rememberSaveable(now.emoji) { mutableStateOf(now.emoji) }
    var note by rememberSaveable(now.note) { mutableStateOf(now.note) }
    val typed = DeviceMark(label, emoji, note)
    val focus = LocalFocusManager.current
    SectionTitle(stringResource(R.string.devices_mark))
    OutlinedTextField(
        value = label,
        onValueChange = { label = it.take(DeviceLabels.LONGEST_LABEL) },
        label = { Text(stringResource(R.string.devices_label)) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag(LABEL_TAG),
    )
    FlowRow(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp)) {
        EMOJIS.forEach { one ->
            FilterChip(
                selected = emoji == one,
                onClick = { emoji = if (emoji == one) "" else one },
                label = { Text(one) },
            )
        }
    }
    OutlinedTextField(
        value = note,
        onValueChange = { note = it.take(DeviceLabels.LONGEST_NOTE) },
        label = { Text(stringResource(R.string.devices_note)) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag(NOTE_TAG),
    )
    Line(stringResource(R.string.devices_mark_who_sees))
    Button(
        onClick = {
            focus.clearFocus()
            onSave(typed)
        },
        enabled = typed != now,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag(SAVE_TAG),
    ) { Text(stringResource(R.string.devices_mark_save)) }
}

private val EMOJIS =
    listOf("📱", "📲", "📺", "💻", "👑", "🧒", "🍳", "🛋️", "🛏️", "🚗", "🎒", "🔴", "🟠", "🟡", "🟢", "🔵", "🟣")

internal const val STAYED_TAG = "device-stayed"
internal const val PAGE_ACTION_TAG = "device-action"
internal const val LABEL_TAG = "device-label"
internal const val NOTE_TAG = "device-note"
internal const val SAVE_TAG = "device-save"
