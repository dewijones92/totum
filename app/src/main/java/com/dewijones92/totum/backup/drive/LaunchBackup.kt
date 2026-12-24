package com.dewijones92.totum.backup.drive

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.tracking

sealed interface LaunchStep {
    data object Finished : LaunchStep
    data class Restored(val summary: BackupService.RestoreSummary) : LaunchStep

    sealed interface Trouble : LaunchStep
    data class RestoreFailed(val location: BackupLocation, val why: String) : Trouble
    data class NeedsAnotherPlace(val where: String) : Trouble
}

class LaunchBackup(
    private val drive: DriveBackup,
    private val operations: Operations,
    private val backingUp: String,
    private val restoring: String,
) {
    suspend fun restore(location: BackupLocation): LaunchStep {
        var result: FirstRestore? = null
        val end = operations.tracking(DRIVE_RESTORE_KEY, OperationKind.TASK, restoring) {
            when (val got = drive.restoreThenUse(location).also { result = it }) {
                is RestoreResult.Restored -> OperationEnd.Done(1)
                FirstRestore.NothingThere -> OperationEnd.Nothing
                is RestoreResult.Failed -> OperationEnd.Failed(got.why)
            }
        }
        return when (val got = result) {
            is RestoreResult.Restored -> LaunchStep.Restored(got.summary)
            FirstRestore.NothingThere -> backUp(location, "nothing to restore; first backup")
            is RestoreResult.Failed -> LaunchStep.RestoreFailed(location, got.why)
            null -> LaunchStep.RestoreFailed(location, (end as? OperationEnd.Failed)?.why ?: "it stopped")
        }
    }

    suspend fun backUp(location: BackupLocation, why: String): LaunchStep {
        drive.chose(location)
        operations.tracking(DRIVE_BACKUP_KEY, OperationKind.TASK, backingUp) {
            if (drive.backUpNow(why)) OperationEnd.Done(1) else OperationEnd.Failed(why)
        }
        val refused = drive.status.value as? DriveBackupStatus.Refused ?: return LaunchStep.Finished
        return LaunchStep.NeedsAnotherPlace(refused.where)
    }

    suspend fun startFresh(location: BackupLocation): LaunchStep =
        if (location.isFolder) {
            backUp(location, "started fresh after a failed restore")
        } else {
            LaunchStep.NeedsAnotherPlace(location.place.words)
        }
}

const val DRIVE_BACKUP_KEY = "drive-backup"
const val DRIVE_RESTORE_KEY = "drive-restore"
