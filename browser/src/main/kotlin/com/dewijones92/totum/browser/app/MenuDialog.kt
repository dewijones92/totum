package com.dewijones92.totum.browser.app

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.browser.app.BrowserHome.Clearing

@Composable
internal fun MenuDialog(home: BrowserHome, onLeave: () -> Unit) {
    var showsAbout by remember { mutableStateOf(false) }
    if (showsAbout) {
        AboutDialog(home.engineAge, onLeave)
        return
    }
    val page = home.shelf.current
    AlertDialog(
        onDismissRequest = onLeave,
        confirmButton = { Item(R.string.menu_shut, onLeave) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (page != null) {
                    Item(R.string.menu_blocker) {
                        onLeave()
                        home.guard.ublock.press(page.session)
                    }
                }
                Item(R.string.menu_blocker_settings) {
                    onLeave()
                    home.guard.ublock.openSettings()
                }
                val awakeLabel =
                    if (home.modes.keepScreenAwake) R.string.menu_screen_awake_on else R.string.menu_screen_awake_off
                Item(awakeLabel) {
                    home.keepScreenAwake(!home.modes.keepScreenAwake)
                    onLeave()
                }
                Item(R.string.menu_full_screen) {
                    onLeave()
                    home.fullScreen(true)
                }
                Item(R.string.menu_clear) {
                    onLeave()
                    home.clearing = Clearing.ASKED
                }
                Item(R.string.menu_about) { showsAbout = true }
            }
        },
    )
}

@Composable
private fun Item(@StringRes says: Int, onClick: () -> Unit) {
    TextButton(onClick = onClick) { Text(stringResource(says)) }
}

@Composable
private fun AboutDialog(age: Long?, onLeave: () -> Unit) {
    AlertDialog(
        onDismissRequest = onLeave,
        confirmButton = { Item(R.string.about_ok, onLeave) },
        title = { Text(stringResource(R.string.about_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(stringResource(R.string.about_blocker, BuildConfig.UBLOCK))
                Text(stringResource(R.string.about_engine, BuildConfig.ENGINE))
                age?.toInt()?.let { Text(pluralStringResource(R.plurals.about_age, it, it)) }
                Text(stringResource(R.string.about_keeps))
            }
        },
    )
}

@Composable
internal fun ClearDialog(home: BrowserHome) {
    val leave = { home.clearing = Clearing.NOT_ASKED }
    val says = when (home.clearing) {
        Clearing.NOT_ASKED -> return
        Clearing.ASKED -> R.string.clear_text
        Clearing.BUSY -> R.string.clear_busy
        Clearing.DONE -> R.string.clear_done
        Clearing.FAILED -> R.string.clear_failed
    }
    AlertDialog(
        onDismissRequest = { if (home.clearing != Clearing.BUSY) leave() },
        confirmButton = {
            when (home.clearing) {
                Clearing.ASKED -> Item(R.string.clear_yes, home::clearEverything)
                Clearing.DONE, Clearing.FAILED -> Item(R.string.about_ok, leave)
                else -> Unit
            }
        },
        dismissButton = { if (home.clearing == Clearing.ASKED) Item(R.string.clear_no, leave) },
        title = { Text(stringResource(R.string.clear_title)) },
        text = { Text(stringResource(says)) },
    )
}
