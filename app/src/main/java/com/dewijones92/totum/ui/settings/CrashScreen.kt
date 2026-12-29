package com.dewijones92.totum.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.diagnostics.CrashRecord
import com.dewijones92.totum.diagnostics.CrashRecords
import com.dewijones92.totum.diagnostics.ReportFate
import com.dewijones92.totum.diagnostics.fate
import com.dewijones92.totum.diagnostics.reportRedactorFor
import com.dewijones92.totum.ui.common.rememberSuspendCopier
import com.dewijones92.totum.ui.report.ReportStatusLine
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun CrashScreen(record: CrashRecord, container: AppContainer, onContinue: () -> Unit) {
    val settings by container.appPreferences.settings.collectAsStateWithLifecycle()
    var reporting by rememberSaveable { mutableStateOf(false) }
    val karaoke = remember { container.karaoke.settings.value }
    val redactor = remember(settings.homeServerBase, settings.homeServerToken, settings.prowlarrApiKey) {
        reportRedactorFor(
            settings.homeServerBase,
            settings.homeServerToken,
            settings.prowlarrApiKey,
            karaoke = karaoke,
            devices = container.myDevices.words.all,
        )
    }
    val note = remember(record) { CrashRecords.noteFor(record) }
    val shownTrace = remember(record, redactor) { redactor.redact(record.stackTrace.trim()) }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .testTag("crash-screen"),
        ) {
            CrashHeader(record, redactor.redact(note.removePrefix("Totum crashed: ")))
            Button(
                onClick = {
                    Diag.log("diagnostics", "crash screen: Report on GitHub tapped (${record.exception})")
                    reporting = true
                },
                modifier = Modifier.fillMaxWidth().testTag("crash-github"),
            ) { Text(stringResource(R.string.report_github_row)) }
            CopyButton(redactor.redact(note) + "\n\n" + shownTrace)
            if (settings.signedInToHome()) SendToPiButton(container)
            TextButton(
                onClick = {
                    Diag.log("diagnostics", "crash screen: Continue tapped")
                    onContinue()
                },
                modifier = Modifier.fillMaxWidth().testTag("crash-continue"),
            ) { Text(stringResource(R.string.crash_continue)) }
            Text(stringResource(R.string.crash_trace_heading), style = MaterialTheme.typography.titleSmall)
            SelectionContainer {
                Text(
                    text = shownTrace,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.testTag("crash-trace"),
                )
            }
        }
    }

    if (reporting) {
        GitHubPreviewDialog(
            settings = settings,
            karaoke = karaoke,
            note = note,
            onBack = { reporting = false },
            onDone = { reporting = false },
            trace = record.stackTrace,
            devices = container.myDevices.words.all,
        )
    }
}

@Composable
private fun CrashHeader(record: CrashRecord, message: String) {
    val whenText = remember(record) {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM)
            .format(Instant.ofEpochMilli(record.atEpochMs).atZone(ZoneId.systemDefault()))
    }
    Text(stringResource(R.string.crash_title), style = MaterialTheme.typography.headlineMedium)
    Text(stringResource(R.string.crash_summary), style = MaterialTheme.typography.bodyMedium)
    Text(
        text = stringResource(R.string.crash_when, whenText, record.thread),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
        text = message,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.testTag("crash-message"),
    )
}

@Composable
private fun CopyButton(text: String) {
    val scope = rememberCoroutineScope()
    val copy = rememberSuspendCopier()
    val what = stringResource(R.string.crash_copy_what)
    OutlinedButton(
        onClick = {
            Diag.log("diagnostics", "crash screen: Copy tapped, ${text.length} chars")
            scope.launch { copy(text, what) }
        },
        modifier = Modifier.fillMaxWidth().testTag("crash-copy"),
    ) { Text(stringResource(R.string.crash_copy)) }
}

@Composable
private fun SendToPiButton(container: AppContainer) {
    var sending by remember { mutableStateOf(false) }
    var fate by remember { mutableStateOf<ReportFate?>(null) }
    val homeReports = container.homeReports
    val waiting by homeReports.waiting.collectAsStateWithLifecycle()
    OutlinedButton(
        enabled = !sending,
        onClick = {
            Diag.log("diagnostics", "crash screen: Send to my Pi tapped")
            sending = true
            homeReports.sendPending { outcome ->
                fate = outcome.fate(homeReports.retriesByItself())
                sending = false
                Diag.log("diagnostics", "crash screen: send to my Pi finished: $outcome")
            }
        },
        modifier = Modifier.fillMaxWidth().testTag("crash-pi"),
    ) { Text(stringResource(R.string.crash_send_pi)) }
    if (sending) {
        Text(stringResource(R.string.crash_sending), style = MaterialTheme.typography.bodySmall)
    } else {
        ReportStatusLine(fate, waiting)
    }
}
