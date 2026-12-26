package com.dewijones92.totum.ui.importexport

import android.content.ContentResolver
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dewijones92.totum.R
import com.dewijones92.totum.backup.drive.BackupPlace
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.LabelledText
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.importexport.ImportSummary
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.WorkThatOutlivesThePage
import com.dewijones92.totum.ui.common.rememberWorkThatOutlivesThePage
import com.dewijones92.totum.ui.importexport.ImportExportViewModel.OpmlExport
import com.dewijones92.totum.ui.importexport.ImportExportViewModel.State
import com.dewijones92.totum.ui.importexport.ImportExportViewModel.Told
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bring subscriptions in from other apps (OPML / NewPipe / Takeout) and write
 * them back out as OPML. File reading/writing is done here against the content
 * resolver; parsing and applying live behind the view model.
 */
@Composable
fun ImportExportScreen(
    container: AppContainer,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    tell: (Message) -> Unit = container.teller::tell,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val messages = ImportExportViewModel.Messages(
        unreadable = stringResource(R.string.backup_failed),
        tooNew = stringResource(R.string.backup_too_new),
        restored = { done -> context.restored(done) },
        importing = stringResource(R.string.import_export_working),
        importedOf = { done, all -> resources.getString(R.string.import_export_done_of, done, all) },
    )
    val viewModel: ImportExportViewModel =
        viewModel(factory = ImportExportViewModel.factory(container, messages))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val signedIn by viewModel.signedIn.collectAsStateWithLifecycle()
    val resolver = context.contentResolver
    val work = rememberWorkThatOutlivesThePage(container.applicationScope, tell)
    var exportMessage by remember { mutableStateOf<String?>(null) }
    val exportDone = stringResource(R.string.import_export_export_done)
    val exportFailed = stringResource(R.string.import_export_export_failed)
    val exporting = stringResource(R.string.export_working)

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        work.scope.launch {
            val content = withContext(Dispatchers.IO) { readText(resolver, uri) }
            if (content != null) viewModel.import(content) else viewModel.couldNotRead()
        }
    }
    // octet-stream (not application/xml) so the picker keeps the ".opml" name
    // instead of appending ".xml" to it.
    val exportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        if (viewModel.busy(EXPORT_KEY)) return@rememberLauncherForActivityResult
        work.scope.launch {
            val told = viewModel.told(EXPORT_KEY, exporting, failed = { exportFailed }) {
                when (val opml = viewModel.buildOpml()) {
                    is OpmlExport.Refused ->
                        Told(resources.getString(R.string.import_export_export_refused, opml.why), worked = false)
                    is OpmlExport.Built -> {
                        val ok = withContext(Dispatchers.IO) { writeText(resolver, uri, opml.text) }
                        Told(if (ok) exportDone else exportFailed, worked = ok)
                    }
                }
            }
            exportMessage = told.message
            work.sayIfThePageIsLeft(told.message, told.worked)
        }
    }

    Surface(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            Header(onBack)
            ImportSection(signedIn) {
                exportMessage = null
                viewModel.clearResult()
                importPicker.launch(arrayOf("*/*"))
            }
            ImportResult(state)
            Spacer(Modifier.height(24.dp))
            ExportSection { exportPicker.launch(EXPORT_FILE_NAME) }
            exportMessage?.let { StatusText(it) }
            Spacer(Modifier.height(24.dp))
            BackupControls(viewModel, resolver, work)
        }
    }
}

/**
 * The backup pair with its own file pickers and status, so the screen above stays about
 * layout rather than about two more activity results.
 */
@Composable
private fun BackupControls(
    viewModel: ImportExportViewModel,
    resolver: ContentResolver,
    work: WorkThatOutlivesThePage,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val offers = LocalSnackbarOffers.current
    var message by remember { mutableStateOf<String?>(null) }
    val making = stringResource(R.string.backup_making)
    val restoring = stringResource(R.string.backup_restoring)
    val written = stringResource(R.string.backup_written)
    val failed = stringResource(R.string.backup_failed)
    val backupPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        if (viewModel.busy(BACKUP_KEY)) return@rememberLauncherForActivityResult
        work.scope.launch {
            val told = viewModel.told(BACKUP_KEY, making, failed = { failed }) {
                val content = viewModel.buildBackup()
                val ok = withContext(Dispatchers.IO) { writeText(resolver, uri, content) }
                Told(if (ok) written else failed, worked = ok)
            }
            message = told.message
            work.sayIfThePageIsLeft(told.message, told.worked)
        }
    }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        if (viewModel.busy(RESTORE_KEY)) return@rememberLauncherForActivityResult
        work.scope.launch {
            val couldNotRestore = { why: String -> resources.getString(R.string.drive_backup_restore_failed_why, why) }
            val told = viewModel.told(RESTORE_KEY, restoring, couldNotRestore) {
                val content = withContext(Dispatchers.IO) { readText(resolver, uri) }
                if (content == null) Told(failed, worked = false) else viewModel.restore(content)
            }
            message = told.message
            work.sayIfThePageIsLeft(told.message, told.worked)
            told.queue?.let { offers?.offerOldQueueBack(context, it) }
        }
    }
    BackupSection(
        onBackUp = { backupPicker.launch(BACKUP_FILE_NAME) },
        onRestore = { restorePicker.launch(arrayOf("*/*")) },
    )
    message?.let { StatusText(it) }
}

/**
 * Full backup and restore, alongside the OPML pair. Kept visibly separate because they
 * are not alternatives: OPML moves subscriptions to *another app*, a backup moves this
 * app's whole state to *another device*.
 */
@Composable
private fun BackupSection(onBackUp: () -> Unit, onRestore: () -> Unit) {
    SectionTitle(stringResource(R.string.backup_section))
    Text(
        text = stringResource(R.string.backup_supporting),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
    Row(modifier = Modifier.padding(16.dp)) {
        Button(onClick = onBackUp) { Text(stringResource(R.string.backup_create)) }
        Spacer(Modifier.width(12.dp))
        OutlinedButton(onClick = onRestore) { Text(stringResource(R.string.backup_restore)) }
    }
}

@Composable
private fun Header(onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
        }
        Text(
            text = stringResource(R.string.import_export_title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun ImportSection(signedIn: Boolean, onPick: () -> Unit) {
    SectionTitle(stringResource(R.string.import_export_import_section))
    BodyText(stringResource(R.string.import_export_import_desc))
    if (!signedIn) BodyText(stringResource(R.string.import_export_signed_out_hint))
    Button(onClick = onPick, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.import_export_import_button))
    }
}

@Composable
private fun ExportSection(onExport: () -> Unit) {
    SectionTitle(stringResource(R.string.import_export_export_section))
    BodyText(stringResource(R.string.import_export_export_desc))
    OutlinedButton(onClick = onExport, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(stringResource(R.string.import_export_export_button))
    }
}

@Composable
internal fun ImportResult(state: State) {
    when (state) {
        State.Idle -> Unit
        is State.Imported -> StatusText(summaryText(state.summary, state.stopped))
        is State.Failed -> StatusText(state.detail)
    }
}

@Composable
private fun summaryText(summary: ImportSummary, stopped: Boolean): String = buildList {
    if (stopped) add(stringResource(R.string.import_export_result_stopped))
    add(stringResource(R.string.import_export_result_added, summary.podcastsAdded, summary.channelsAdded))
    if (summary.alreadyPresent > 0) add(stringResource(R.string.import_export_result_already, summary.alreadyPresent))
    if (summary.channelsSkippedSignedOut > 0) {
        add(stringResource(R.string.import_export_result_skipped, summary.channelsSkippedSignedOut))
    }
    if (summary.failed > 0) add(stringResource(R.string.import_export_result_failed, summary.failed))
}.joinToString("\n")

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun BodyText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun StatusText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

private const val BACKUP_FILE_NAME = "totum-backup.json"

private const val EXPORT_FILE_NAME = "subscriptions.opml"

private fun readText(resolver: ContentResolver, uri: Uri): String? = runCatching {
    checkNotNull(resolver.openInputStream(uri)) { "no way to read it" }.use { LabelledText.decode(it.readBytes()) }
}.onFailure { Diag.warn("backup", "the picked file could not be read: ${it.withoutAddresses()}") }.getOrNull()

/** "wt", because a plain "w" leaves the end of a longer file that is written over. */
private fun writeText(resolver: ContentResolver, uri: Uri, text: String): Boolean = runCatching {
    checkNotNull(resolver.openOutputStream(uri, "wt")) { "no way to write it" }.use { it.write(text.toByteArray()) }
}.onFailure { Diag.warn("backup", "the picked file could not be written: ${it.withoutAddresses()}") }.isSuccess

private fun Throwable.withoutAddresses() = BackupPlace.withoutAddresses(toString())

private const val EXPORT_KEY = "export-opml"
private const val BACKUP_KEY = "backup-file"
private const val RESTORE_KEY = "restore-file"
