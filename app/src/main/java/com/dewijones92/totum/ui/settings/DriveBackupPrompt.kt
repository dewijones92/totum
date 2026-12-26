package com.dewijones92.totum.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.backup.drive.BackupLocation
import com.dewijones92.totum.backup.drive.LaunchBackup
import com.dewijones92.totum.backup.drive.LaunchStep
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.diagnostics.runningUnderInstrumentation
import com.dewijones92.totum.stars.observeYourPlaylists
import com.dewijones92.totum.tell.Teller
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private enum class Ask { NOTHING, BACK_UP, RESTORE }

@Stable
private class LaunchRun(private val scope: CoroutineScope, private val onEnded: (LaunchStep) -> Unit) {
    var working by mutableStateOf(false)
        private set
    var trouble by mutableStateOf<LaunchStep.Trouble?>(null)

    fun go(step: suspend () -> LaunchStep) {
        working = true
        scope.launch {
            try {
                val next = step()
                Diag.log("backup", "launch prompt: $next")
                trouble = next as? LaunchStep.Trouble
                if (trouble == null) onEnded(next)
            } finally {
                working = false
            }
        }
    }
}

private suspend fun whatToAsk(container: AppContainer): Ask = when {
    runningUnderInstrumentation() -> Ask.NOTHING
    container.driveBackup.isSetUp || container.driveBackup.neverAsk -> Ask.NOTHING
    container.playHistoryStore.observe().first().isEmpty() &&
        container.localPlaylistStore.observeYourPlaylists().first().isEmpty() -> Ask.RESTORE
    else -> Ask.BACK_UP
}

private fun Teller.tell(ended: LaunchStep, context: Context) {
    when (ended) {
        is LaunchStep.Restored ->
            wentWell(context.getString(R.string.drive_backup_restored, ended.summary.readable()), "backup")
        is LaunchStep.BackupFailed -> failed(context.getString(R.string.drive_backup_first_failed, ended.why), "backup")
        else -> Unit
    }
}

@Composable
fun DriveBackupPrompt(container: AppContainer) {
    val drive = container.driveBackup
    var ask by rememberSaveable { mutableStateOf<Ask?>(null) }
    LaunchedEffect(Unit) {
        if (ask != null) return@LaunchedEffect
        ask = whatToAsk(container)
        Diag.log("backup", "launch prompt: $ask (setUp=${drive.isSetUp} neverAsk=${drive.neverAsk})")
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backingUp = stringResource(R.string.drive_backup_working)
    val restoring = stringResource(R.string.drive_backup_restoring)
    val launch = remember(drive) { LaunchBackup(drive, container.operations, backingUp, restoring) }
    val run = remember(drive) {
        LaunchRun(scope) { ended ->
            ask = Ask.NOTHING
            container.teller.tell(ended, context)
        }
    }
    val pickers = rememberDriveLocationPickers { location ->
        val backUpThere = ask != Ask.RESTORE || run.trouble is LaunchStep.NeedsAnotherPlace
        run.go {
            if (backUpThere) launch.backUp(location, "location chosen at launch") else launch.restore(location)
        }
    }
    if (run.working) return
    run.trouble?.let { now ->
        LaunchTroubleDialog(
            trouble = now,
            pickers = pickers,
            onTryAgain = { location -> run.go { launch.restore(location) } },
            onStartFresh = { location -> run.go { launch.startFresh(location) } },
            onNotNow = {
                run.trouble = null
                ask = Ask.NOTHING
                Diag.log("backup", "launch prompt: not now, after $now")
            },
        )
        return
    }
    val showing = ask ?: return
    if (showing == Ask.NOTHING) return
    AskDialog(
        restore = showing == Ask.RESTORE,
        pickers = pickers,
        onNotNow = {
            ask = Ask.NOTHING
            Diag.log("backup", "launch prompt: not now")
        },
        onNever = {
            drive.neverAsk = true
            ask = Ask.NOTHING
        },
    )
}

@Composable
private fun AskDialog(restore: Boolean, pickers: DriveLocationPickers, onNotNow: () -> Unit, onNever: () -> Unit) {
    AlertDialog(
        modifier = Modifier.testTag(DRIVE_BACKUP_PROMPT_TAG),
        onDismissRequest = onNotNow,
        title = {
            val title = if (restore) R.string.drive_backup_prompt_restore_title else R.string.drive_backup_prompt_title
            Text(stringResource(title))
        },
        text = {
            val body = if (restore) R.string.drive_backup_prompt_restore_body else R.string.drive_backup_prompt_body
            Text(stringResource(body))
        },
        confirmButton = {
            Column {
                TextButton(onClick = pickers.folder) { Text(stringResource(R.string.drive_backup_choose_folder)) }
                val fileLabel =
                    if (restore) R.string.drive_backup_choose_existing_file else R.string.drive_backup_choose_file
                TextButton(onClick = if (restore) pickers.existingFile else pickers.file) {
                    Text(stringResource(fileLabel))
                }
                TextButton(onClick = onNotNow) { Text(stringResource(R.string.drive_backup_not_now)) }
                TextButton(onClick = onNever) { Text(stringResource(R.string.drive_backup_never)) }
            }
        },
    )
}

@Composable
internal fun LaunchTroubleDialog(
    trouble: LaunchStep.Trouble,
    pickers: DriveLocationPickers,
    onTryAgain: (BackupLocation) -> Unit,
    onStartFresh: (BackupLocation) -> Unit,
    onNotNow: () -> Unit,
) {
    val failed = trouble as? LaunchStep.RestoreFailed
    AlertDialog(
        modifier = Modifier.testTag(DRIVE_BACKUP_TROUBLE_TAG),
        onDismissRequest = onNotNow,
        title = {
            val title =
                if (failed != null) R.string.drive_backup_trouble_title else R.string.drive_backup_another_place_title
            Text(stringResource(title))
        },
        text = {
            val body = when (trouble) {
                is LaunchStep.RestoreFailed -> stringResource(R.string.drive_backup_trouble_body, trouble.why)
                is LaunchStep.NeedsAnotherPlace ->
                    stringResource(R.string.drive_backup_another_place_body, trouble.where)
            }
            Text(body, Modifier.verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            Column {
                failed?.let {
                    TextButton(onClick = { onTryAgain(it.location) }) {
                        Text(stringResource(R.string.drive_backup_try_again))
                    }
                }
                TextButton(onClick = pickers.folder) {
                    Text(stringResource(R.string.drive_backup_choose_another_folder))
                }
                TextButton(onClick = if (failed != null) pickers.existingFile else pickers.file) {
                    val existing = R.string.drive_backup_choose_another_file
                    Text(stringResource(if (failed != null) existing else R.string.drive_backup_new_file))
                }
                failed?.let {
                    TextButton(onClick = { onStartFresh(it.location) }) {
                        Text(stringResource(R.string.drive_backup_start_fresh))
                    }
                }
                TextButton(onClick = onNotNow) { Text(stringResource(R.string.drive_backup_not_now)) }
            }
        },
    )
}

const val DRIVE_BACKUP_PROMPT_TAG = "drive-backup-prompt"
const val DRIVE_BACKUP_TROUBLE_TAG = "drive-backup-trouble"
