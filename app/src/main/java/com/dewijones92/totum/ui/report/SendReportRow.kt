package com.dewijones92.totum.ui.report

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.diagnostics.ReportFate
import com.dewijones92.totum.diagnostics.ReportStatus
import com.dewijones92.totum.diagnostics.WaitingReports
import com.dewijones92.totum.diagnostics.diagnosticsNote
import com.dewijones92.totum.ui.settings.ReportDialog
import com.dewijones92.totum.ui.settings.reportsToHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun SendReportRow(container: AppContainer, place: ReportPlace) {
    val submitter = container.reportSubmitter
    val saving by submitter.inFlight.collectAsStateWithLifecycle()
    val last by submitter.last.collectAsStateWithLifecycle()
    val completed by submitter.completed.collectAsStateWithLifecycle()
    val completedOnArrival = remember { submitter.completed.value }
    val reportedHere = completed > completedOnArrival
    var asking by rememberSaveable { mutableStateOf(false) }
    val noteWhenEmpty = stringResource(place.noteWhenEmpty)
    val appSettings by container.appPreferences.settings.collectAsStateWithLifecycle()
    val toGitHub = !appSettings.reportsToHome()
    val homeReports = container.homeReports
    val waiting by homeReports.waiting.collectAsStateWithLifecycle()
    LaunchedEffect(completed, saving) { withContext(Dispatchers.IO) { homeReports.refreshWaiting() } }

    if (asking) {
        ReportDialog(
            container = container,
            onDismiss = { asking = false },
            onSendToPi = { typed, screenshots ->
                asking = false
                submitter.submit(diagnosticsNote(typed, noteWhenEmpty), screenshots, place.from)
            },
        )
    }

    val title = when {
        saving > 0 -> R.string.settings_diagnostics_saving
        toGitHub -> place.titleForGitHub
        else -> place.title
    }
    PlacedRow(
        place = place,
        onClick = {
            Diag.log("diagnostics", "dewidebug ${place.from} report row tapped (in flight=$saving, last=$last)")
            asking = true
        },
    ) {
        Text(
            stringResource(title),
            style = if (place == ReportPlace.LIBRARY) {
                MaterialTheme.typography.titleMedium
            } else {
                MaterialTheme.typography.bodyLarge
            },
        )
        val status = if (toGitHub) null else ReportStatus.of(last.takeIf { reportedHere }, waiting)
        if (status == null || !place.oneLineOnly) {
            Text(
                stringResource(if (toGitHub) R.string.report_github_row_summary else place.line),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        status?.let { ReportStatusLine(it) }
    }
}

@Composable
private fun PlacedRow(place: ReportPlace, onClick: () -> Unit, words: @Composable () -> Unit) = when (place) {
    ReportPlace.SETTINGS -> Column(
        Modifier
            .fillMaxWidth()
            .testTag(place.tag)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) { words() }

    ReportPlace.LIBRARY -> Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .testTag(place.tag)
                .clickable(role = Role.Button, onClick = onClick)
                .heightIn(min = EASY_TO_HIT)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) { words() }
    }
}

private val EASY_TO_HIT = 72.dp

internal const val WAITING_REPORTS_TAG = "diagnostics-waiting"

/** The one line about how reports stand, on every screen that sends them. */
@Composable
internal fun ReportStatusLine(last: ReportFate?, waiting: WaitingReports) {
    ReportStatus.of(last, waiting)?.let { ReportStatusLine(it) }
}

@Composable
private fun ReportStatusLine(status: ReportStatus) {
    Text(
        text = status.words(LocalResources.current),
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.testTag(WAITING_REPORTS_TAG),
    )
}
