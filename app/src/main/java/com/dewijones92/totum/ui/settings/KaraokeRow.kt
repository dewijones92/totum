package com.dewijones92.totum.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.karaoke.Karaoke
import com.dewijones92.totum.karaoke.KaraokeAddress

/** Says on or off, never the address: a picture of this page may go into a report. */
@Composable
internal fun KaraokeRow(karaoke: Karaoke) {
    val settings by karaoke.settings.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    NavRow(
        label = stringResource(R.string.settings_karaoke),
        summary = stringResource(if (settings.isOn) R.string.settings_karaoke_on else R.string.settings_karaoke_off),
        onClick = { editing = true },
    )
    if (editing) {
        KaraokeAddressDialog(settings.address, onSave = karaoke::setAddress) { editing = false }
    }
}

@Composable
private fun KaraokeAddressDialog(saved: String, onSave: (String) -> Unit, onDone: () -> Unit) {
    var typed by remember { mutableStateOf(saved) }
    val wrong = typed.isNotBlank() && KaraokeAddress.parse(typed) == null
    val saveAndClose = { address: String ->
        onSave(address)
        onDone()
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.settings_karaoke)) },
        text = {
            Column {
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = { Text(stringResource(R.string.settings_karaoke_address)) },
                    isError = wrong,
                    supportingText = if (wrong) {
                        { Text(stringResource(R.string.settings_karaoke_wrong)) }
                    } else {
                        null
                    },
                    modifier = Modifier.testTag(KARAOKE_ADDRESS_TAG),
                )
                Text(stringResource(R.string.settings_karaoke_private), Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { saveAndClose(typed) }, enabled = typed.isNotBlank() && !wrong) {
                Text(stringResource(R.string.settings_karaoke_save))
            }
        },
        dismissButton = {
            TextButton(onClick = { if (saved.isBlank()) onDone() else saveAndClose("") }) {
                val close = R.string.podcast_refresh_failed_dismiss
                Text(stringResource(if (saved.isBlank()) close else R.string.settings_karaoke_remove))
            }
        },
    )
}

const val KARAOKE_ADDRESS_TAG = "karaoke-address"
