package com.dewijones92.totum.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.jobs.BackgroundCheck
import com.dewijones92.totum.jobs.LastRuns
import com.dewijones92.totum.jobs.lastLookLine
import com.dewijones92.totum.ui.common.LocalNow

@Composable
internal fun BackgroundChecksRow(container: AppContainer) {
    val metered = remember(container, LocalNow.current) { container.networkHealth.now().metered }
    BackgroundChecksRow(container.lastRuns, metered)
}

@Composable
internal fun BackgroundChecksRow(lastRuns: LastRuns, metered: Boolean) {
    val runs by lastRuns.observeAll().collectAsStateWithLifecycle()
    val context = LocalContext.current
    val now = LocalNow.current.toEpochMilli()
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(stringResource(R.string.settings_checks), style = MaterialTheme.typography.bodyLarge)
        BackgroundCheck.entries.forEach { check ->
            Text(
                context.lastLookLine(check, runs[check.job], now, metered),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
