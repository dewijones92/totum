package com.dewijones92.totum.ui.browser

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.browser.BrowserApp
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.parts.PartPinButton
import com.dewijones92.totum.parts.TotumPart
import com.dewijones92.totum.ui.library.PartMenu
import com.dewijones92.totum.update.UpdateInstall
import com.dewijones92.totum.update.isFor

@Composable
internal fun BrowserTile(browser: BrowserApp?, onOpen: () -> Unit) {
    if (browser == null) return
    val context = LocalContext.current
    val status by browser.check.status.collectAsStateWithLifecycle()
    val install by browser.installer.state.collectAsStateWithLifecycle()
    var isInstalled by remember { mutableStateOf(browser.isInstalled) }
    var resumed by remember { mutableStateOf(0) }
    LifecycleResumeEffect(browser) {
        isInstalled = browser.isInstalled
        resumed++
        onPauseOrDispose {}
    }
    LaunchedEffect(isInstalled, resumed) { browser.look() }
    val newer = remember(status, resumed) { browser.newer(status) }
    BrowserTile(
        isInstalled = isInstalled,
        newer = newer,
        install = install.takeUnless { it is UpdateInstall.Ready && !it.isFor(newer) } ?: UpdateInstall.Idle,
        onOpen = onOpen,
        onGet = { browser.get(context, newer) },
    )
}

@Composable
internal fun BrowserTile(
    isInstalled: Boolean,
    newer: Release?,
    install: UpdateInstall,
    onOpen: () -> Unit,
    onGet: () -> Unit,
) {
    val getting = gettingSays(install)
    PartMenu(TotumPart.BROWSER, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { showMenu ->
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.large)
                .combinedClickable(
                    onClick = if (isInstalled) onOpen else onGet,
                    onLongClickLabel = stringResource(R.string.part_home),
                    onLongClick = showMenu,
                )
                .testTag(BROWSER_TILE_TAG),
        ) {
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 16.dp, end = 4.dp),
            ) {
                Column(Modifier.weight(1f).padding(top = 4.dp)) {
                    Text(stringResource(R.string.browser_tile), style = MaterialTheme.typography.titleMedium)
                    Line(if (isInstalled) stringResource(R.string.browser_tile_open) else getting ?: offerSays(newer))
                    if (isInstalled && newer != null) {
                        Line(getting ?: stringResource(R.string.browser_tile_update))
                        Button(onClick = onGet, modifier = Modifier.padding(top = 8.dp)) {
                            Text(stringResource(R.string.browser_tile_update_button, newer.version.toString()))
                        }
                    }
                }
                PartPinButton(TotumPart.BROWSER, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        }
    }
}

@Composable
private fun Line(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun offerSays(newest: Release?): String {
    val megabytes = newest?.apk?.sizeBytes?.let { (it / BYTES_IN_A_MEGABYTE).toInt() }
    return when {
        newest == null -> stringResource(R.string.browser_tile_nothing)
        megabytes == null -> stringResource(R.string.browser_tile_get_unknown)
        else -> stringResource(R.string.browser_tile_get, megabytes)
    }
}

@Composable
private fun gettingSays(install: UpdateInstall): String? = when (install) {
    UpdateInstall.Idle -> null
    is UpdateInstall.Checking -> stringResource(R.string.browser_tile_asking)
    is UpdateInstall.Downloading -> stringResource(R.string.browser_tile_loading, install.percent ?: 0)
    is UpdateInstall.Ready ->
        stringResource(if (install.allowAsked) R.string.browser_tile_allow else R.string.browser_tile_ready)
    is UpdateInstall.Refused -> stringResource(R.string.browser_tile_failed, install.why)
    is UpdateInstall.Failed -> if (install.isBeingReplaced) {
        stringResource(R.string.browser_tile_later)
    } else {
        stringResource(R.string.browser_tile_failed, install.why)
    }
}

const val BROWSER_TILE_TAG = "library-browser-tile"

private const val BYTES_IN_A_MEGABYTE = 1_000_000L
