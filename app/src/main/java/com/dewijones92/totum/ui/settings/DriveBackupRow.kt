package com.dewijones92.totum.ui.settings

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.backup.drive.BackupCopies
import com.dewijones92.totum.backup.drive.BackupPlace
import com.dewijones92.totum.backup.drive.DRIVE_BACKUP_KEY
import com.dewijones92.totum.backup.drive.DRIVE_RESTORE_KEY
import com.dewijones92.totum.backup.drive.DriveBackup
import com.dewijones92.totum.backup.drive.DriveBackupStatus
import com.dewijones92.totum.backup.drive.RestoreResult
import com.dewijones92.totum.backup.drive.backUpEnd
import com.dewijones92.totum.jobs.BackupCheckWorker
import com.dewijones92.totum.jobs.LastRun
import com.dewijones92.totum.jobs.LastRuns
import com.dewijones92.totum.jobs.agoText
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.ui.common.LocalNow
import com.dewijones92.totum.ui.common.rememberWorkThatOutlivesThePage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun DriveBackupRow(
    drive: DriveBackup,
    operations: Operations? = null,
    lastRuns: LastRuns? = null,
    outlivesThePage: CoroutineScope? = null,
    tell: (Message) -> Unit = {},
) {
    val status by drive.status.collectAsStateWithLifecycle()
    val place by drive.place.collectAsStateWithLifecycle()
    val notSetUp = status is DriveBackupStatus.NotSetUp || status is DriveBackupStatus.Refused
    val onlyHere = place?.onlyOnThisPhone == true
    val checked by (lastRuns?.observe(BackupCheckWorker.JOB_NAME) ?: flowOf(null)).collectAsStateWithLifecycle(null)
    val context = LocalContext.current
    val checkedAt = LocalNow.current.toEpochMilli()
    val work = rememberWorkThatOutlivesThePage(outlivesThePage, tell)
    val backingUp = stringResource(R.string.drive_backup_working)
    val backUp: (String) -> Unit = { why ->
        if (operations?.isRunning(DRIVE_BACKUP_KEY) != true) {
            work.scope.launch {
                operations.tracking(DRIVE_BACKUP_KEY, OperationKind.TASK, backingUp) {
                    drive.backUpEnd(why)
                }
            }
        }
    }
    var restoring by remember { mutableStateOf(false) }
    var restored by remember { mutableStateOf<String?>(null) }
    val pickers = rememberDriveLocationPickers { location ->
        drive.chose(location)
        backUp("location chosen in Settings")
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag(DRIVE_BACKUP_TAG)) {
        Text(
            stringResource(if (onlyHere) R.string.drive_backup_title_phone else R.string.drive_backup_title),
            style = MaterialTheme.typography.bodyLarge,
        )
        if (!notSetUp) BackupDestinationSummary(place, onlyHere)
        Text(
            statusText(status),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!notSetUp) {
            checked?.let { run ->
                Text(
                    backupCheckText(context, run) { then -> context.agoText(then, checkedAt) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        restored?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        FlowRow {
            if (notSetUp) {
                TextButton(onClick = pickers.folder) { Text(stringResource(R.string.drive_backup_choose_folder)) }
                TextButton(onClick = pickers.file) { Text(stringResource(R.string.drive_backup_choose_file)) }
            } else {
                if (onlyHere) {
                    TextButton(onClick = pickers.file) { Text(stringResource(R.string.drive_backup_choose_file)) }
                }
                TextButton(onClick = { backUp("Back up now") }) {
                    Text(stringResource(R.string.drive_backup_now))
                }
                TextButton(onClick = { restoring = true }) { Text(stringResource(R.string.drive_backup_restore)) }
                TextButton(onClick = drive::turnOff) { Text(stringResource(R.string.drive_backup_turn_off)) }
            }
        }
    }
    if (restoring) {
        RestoreDialog(drive, operations, work.scope, onClosed = { restoring = false }, onDone = { summary, worked ->
            restoring = false
            restored = summary
            work.sayIfThePageIsLeft(summary, worked)
        })
    }
}

@Composable
private fun RestoreDialog(
    drive: DriveBackup,
    operations: Operations?,
    scope: CoroutineScope,
    onClosed: () -> Unit,
    onDone: (String, Boolean) -> Unit,
) {
    val restoringText = stringResource(R.string.drive_backup_restoring)
    var copies by remember { mutableStateOf<BackupCopies?>(null) }
    val restoredText = stringResource(R.string.drive_backup_restored)
    val failedText = stringResource(R.string.drive_backup_restore_failed)
    val failedWhyText = stringResource(R.string.drive_backup_restore_failed_why)
    LaunchedEffect(Unit) { copies = drive.copies() }
    AlertDialog(
        onDismissRequest = onClosed,
        title = { Text(stringResource(R.string.drive_backup_restore_title)) },
        text = {
            Column {
                Text(stringResource(R.string.drive_backup_restore_merges), style = MaterialTheme.typography.bodySmall)
                val listed = copies
                when {
                    listed == null -> Text(stringResource(R.string.drive_backup_loading))
                    listed is BackupCopies.Unlisted -> Text(stringResource(R.string.drive_backup_unlisted, listed.why))
                    listed.usable.isEmpty() -> Text(stringResource(R.string.drive_backup_no_copies))
                }
                listed?.usable.orEmpty().forEach { (copy, folder) ->
                    Text(
                        "${copy.name} · ${clock(copy.modifiedAtMs, "d MMM HH:mm")} · ${folder.where}",
                        modifier = Modifier.fillMaxWidth().clickable(
                            enabled = operations?.isRunning(DRIVE_RESTORE_KEY) != true,
                        ) {
                            scope.launch {
                                var said = failedText
                                var worked = false
                                operations.tracking(DRIVE_RESTORE_KEY, OperationKind.TASK, restoringText) {
                                    when (val result = drive.restore(copy, folder)) {
                                        is RestoreResult.Restored -> OperationEnd.Done(1).also {
                                            said = String.format(restoredText, result.summary.readable())
                                            worked = true
                                        }
                                        is RestoreResult.Failed -> OperationEnd.Failed(result.why).also {
                                            said = String.format(failedWhyText, result.why)
                                        }
                                    }
                                }
                                onDone(said, worked)
                            }
                        }.padding(vertical = 10.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onClosed) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun BackupDestinationSummary(place: BackupPlace?, onlyHere: Boolean) {
    place?.let { current ->
        Text(
            text = backupPlaceLabel(current),
            style = MaterialTheme.typography.labelMedium,
            color = if (onlyHere) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
    }
    if (onlyHere) {
        Text(
            stringResource(R.string.drive_backup_only_on_this_phone),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            stringResource(R.string.drive_backup_phone_not_drive_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun backupPlaceLabel(place: BackupPlace): String {
    val res = backupPlaceLabelRes(place.kind)
    return if (place.kind == BackupPlace.Kind.OTHER_APP) stringResource(res, place.words) else stringResource(res)
}

internal fun backupPlaceLabelRes(kind: BackupPlace.Kind): Int = when (kind) {
    BackupPlace.Kind.DRIVE -> R.string.drive_backup_place_drive
    BackupPlace.Kind.PHONE -> R.string.drive_backup_place_phone
    BackupPlace.Kind.REMOVABLE -> R.string.drive_backup_place_removable
    BackupPlace.Kind.OTHER_APP -> R.string.drive_backup_place_other
}

@Composable
private fun statusText(status: DriveBackupStatus): String = when (status) {
    DriveBackupStatus.NotSetUp -> stringResource(R.string.drive_backup_not_set_up)
    DriveBackupStatus.Waiting -> stringResource(R.string.drive_backup_waiting)
    is DriveBackupStatus.Done -> stringResource(R.string.drive_backup_done, clock(status.atMs, "HH:mm"), status.where)
    is DriveBackupStatus.Refused -> stringResource(R.string.drive_backup_refused, status.where)
    is DriveBackupStatus.Failed -> stringResource(
        R.string.drive_backup_failed,
        clock(status.atMs, "HH:mm"),
        status.reason
    )
}

private fun backupCheckText(context: Context, run: LastRun, ago: (Long) -> String): String =
    if (run.succeeded) {
        context.getString(R.string.drive_backup_checked, ago(run.ranAtMs))
    } else {
        val failed = context.getString(R.string.drive_backup_check_failed, run.detail)
        run.lastSucceededAtMs?.let { context.getString(R.string.drive_backup_check_failed_since, failed, ago(it)) }
            ?: failed
    }

private fun clock(epochMs: Long, pattern: String): String =
    DateTimeFormatter.ofPattern(pattern).format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))

const val DRIVE_BACKUP_TAG = "drive-backup"

internal fun BackupService.RestoreSummary.readable(): String =
    "$subscriptions subscriptions, $playlists playlists, $groupMembers group members, " +
        "$history history items, $progressEntries positions, kept $keptNewer newer places"
