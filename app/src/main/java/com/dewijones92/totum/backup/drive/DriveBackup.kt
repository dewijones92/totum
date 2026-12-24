package com.dewijones92.totum.backup.drive

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.BackupCodec
import com.dewijones92.totum.data.backup.BackupReadResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate

sealed interface DriveBackupStatus {
    data object NotSetUp : DriveBackupStatus
    data class Done(val atMs: Long, val bytes: Int, val where: String) : DriveBackupStatus
    data class Failed(val atMs: Long, val reason: String, val where: String) : DriveBackupStatus
    data class Refused(val where: String) : DriveBackupStatus
    data object Waiting : DriveBackupStatus
}

sealed interface BackupCheck {
    data object NotSetUp : BackupCheck
    data class Readable(val copy: BackupCopy, val where: String, val bytes: Int) : BackupCheck
    data class Unreadable(val why: String, val where: String?) : BackupCheck
}

sealed interface BackupCopies {
    val usable: List<Pair<BackupCopy, BackupFolder>>

    data class Listed(override val usable: List<Pair<BackupCopy, BackupFolder>>) : BackupCopies
    data class Unlisted(val why: String, override val usable: List<Pair<BackupCopy, BackupFolder>>) : BackupCopies
}

sealed interface FirstRestore {
    data object NothingThere : FirstRestore
}

sealed interface RestoreResult : FirstRestore {
    data class Restored(val summary: BackupService.RestoreSummary) : RestoreResult
    data class Failed(val why: String) : RestoreResult
}

private sealed interface CopyRead {
    data class Good(val backup: Backup, val bytes: Int) : CopyRead
    data class Bad(val why: String) : CopyRead
}

class DriveBackup(
    private val service: BackupService,
    private val locations: BackupLocationStore,
    private val open: (BackupLocation) -> BackupFolder,
    private val phoneCopies: BackupFolder,
    private val today: () -> LocalDate = LocalDate::now,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutableStatus = MutableStateFlow(
        if (locations.current == null) DriveBackupStatus.NotSetUp else DriveBackupStatus.Waiting,
    )
    val status: StateFlow<DriveBackupStatus> = mutableStatus.asStateFlow()
    private val mutablePlace = MutableStateFlow(locations.current?.place)
    val place: StateFlow<BackupPlace?> = mutablePlace.asStateFlow()
    private val writing = Mutex()

    val isSetUp: Boolean get() = locations.current != null

    var neverAsk: Boolean
        get() = locations.neverAsk
        set(value) {
            locations.neverAsk = value
        }

    fun diagnostics(): Map<String, String> = mapOf(
        "backup.location" to (locations.current?.toString() ?: "none"),
        "backup.neverAsk" to locations.neverAsk.toString(),
        "backup.status" to when (val s = status.value) {
            DriveBackupStatus.NotSetUp -> "not set up"
            DriveBackupStatus.Waiting -> "waiting for a change"
            is DriveBackupStatus.Done -> "done at ${java.time.Instant.ofEpochMilli(s.atMs)}, ${s.bytes}B"
            is DriveBackupStatus.Refused -> "refused: ${s.where} holds a backup this phone never restored or wrote"
            is DriveBackupStatus.Failed -> "FAILED at ${java.time.Instant.ofEpochMilli(s.atMs)}: ${s.reason}"
        },
    )

    suspend fun backUpNow(reason: String): Boolean = withContext(Dispatchers.IO) { backUpOnIo(reason) }

    private suspend fun backUpOnIo(reason: String): Boolean = writing.withLock {
        val location = locations.current ?: return@withLock false.also {
            Diag.log(TAG, "not backing up ($reason): no Drive location chosen")
        }
        val drive = open(location)
        runCatching {
            if (!locations.isOurs(location)) {
                if (keepWhatIsThere(drive) == Kept.NO_ROOM) return@withLock refuse(drive)
                locations.makeOurs(location)
            }
            val text = BackupCodec.encode(service.create(includeQueue = false))
            drive.write(LATEST, text)
            val dailies = if (location.isFolder) drive else phoneCopies
            val todays = dailyName(today())
            if (dailies.list().none { it.name == todays }) dailies.write(todays, text)
            prune(dailies)
            text.length
        }.fold(
            onSuccess = { bytes ->
                mutableStatus.value = DriveBackupStatus.Done(now(), bytes, drive.where)
                Diag.log(TAG, "backed up ($reason): $bytes bytes to ${drive.logged}")
                true
            },
            onFailure = { error ->
                val why = error.told()
                mutableStatus.value = DriveBackupStatus.Failed(now(), why, drive.where)
                Diag.warn(TAG, "backup ($reason) to ${drive.logged} failed: $why")
                false
            },
        )
    }

    private suspend fun keepWhatIsThere(drive: BackupFolder): Kept {
        val names = drive.listWhole().map { it.name }
        val taken = names.toMutableSet()
        names.filter { it.isCurrentName() }.forEach { name ->
            val under = keptNames(name, today()).first { it !in taken }
            if (drive.keep(name, under) == Kept.NO_ROOM) return Kept.NO_ROOM
            taken += under
            Diag.log(TAG, "dewidebug $name was in ${drive.logged} before this phone wrote there; safe as $under")
        }
        return Kept.SAFE
    }

    private fun refuse(drive: BackupFolder): Boolean {
        Diag.warn(TAG, "not backing up to ${drive.logged}: it holds a backup this phone never restored or wrote")
        turnOff()
        mutableStatus.value = DriveBackupStatus.Refused(drive.where)
        return false
    }

    suspend fun copies(location: BackupLocation? = locations.current): BackupCopies {
        location ?: return BackupCopies.Listed(emptyList())
        val drive = open(location)
        val there = runCatching { drive.list() }.orCancelled()
        val onDrive = there.getOrDefault(emptyList())
            .filter { it.name.isCurrentName() || it.name.isKeptName() }
            .map { it to drive }
        val here = if (location.isFolder) {
            emptyList()
        } else {
            phoneCopies.list().filter { it.name.isDailyName() }.map { it to phoneCopies }
        }
        val all = (onDrive + here).sortedWith(NEWEST_FIRST_KEPT_LAST)
        val why = there.exceptionOrNull()?.told() ?: return BackupCopies.Listed(all)
        Diag.warn(TAG, "could not list ${drive.logged}: $why")
        return BackupCopies.Unlisted(why, all)
    }

    suspend fun checkLatest(why: String): BackupCheck = withContext(Dispatchers.IO) {
        val location = locations.current
            ?: return@withContext BackupCheck.NotSetUp.also { Diag.log(TAG, "backup check ($why): no Drive location") }
        val copies = copies(location)
        if (copies is BackupCopies.Unlisted) {
            return@withContext BackupCheck.Unreadable(couldNotLook(copies.why), open(location).where)
        }
        val newest = copies.usable.firstOrNull()
            ?: return@withContext BackupCheck.Unreadable("no backup copy was found", open(location).where).also {
                Diag.warn(TAG, "backup check ($why): no copy found at ${open(location).logged}")
            }
        val (copy, folder) = newest
        when (val read = read(copy, folder)) {
            is CopyRead.Bad -> BackupCheck.Unreadable(read.why, folder.where)
            is CopyRead.Good -> BackupCheck.Readable(copy, folder.where, read.bytes).also {
                Diag.log(
                    TAG,
                    "dewidebug backup check ($why): ${copy.name} from ${folder.logged} reads fine [${read.bytes}B " +
                        "modified=${java.time.Instant.ofEpochMilli(copy.modifiedAtMs)} " +
                        "subscriptions=${read.backup.subscriptions.size}]",
                )
            }
        }
    }

    private suspend fun read(copy: BackupCopy, from: BackupFolder): CopyRead {
        val text = runCatching { withContext(Dispatchers.IO) { from.read(copy.name) } }.orCancelled()
        val parsed = text.getOrNull()?.let { withContext(Dispatchers.Default) { BackupCodec.decode(it) } }
        val why = when (parsed) {
            is BackupReadResult.Ok -> return CopyRead.Good(parsed.backup, text.getOrNull().orEmpty().length)
            is BackupReadResult.Unreadable -> "${copy.name} is not a readable backup (${parsed.detail})"
            is BackupReadResult.TooNew ->
                "${copy.name} comes from a newer Totum (backup version ${parsed.fileVersion}, this one reads " +
                    "${parsed.supported})"
            null -> text.exceptionOrNull()?.let { "${copy.name} could not be opened: ${it.told()}" }
                ?: "${copy.name} is empty or missing"
        }
        Diag.warn(TAG, "$why [${from.logged}]")
        return CopyRead.Bad(why)
    }

    @Suppress("TooGenericExceptionCaught")
    suspend fun restore(
        copy: BackupCopy,
        from: BackupFolder,
        location: BackupLocation? = locations.current,
    ): RestoreResult =
        when (val read = read(copy, from)) {
            is CopyRead.Bad -> RestoreResult.Failed(read.why)
            is CopyRead.Good -> try {
                val summary = service.restore(read.backup.copy(queue = emptyList()))
                val latest = copy.name == LATEST
                if (latest) location?.let(locations::makeOurs)
                Diag.log(TAG, "restored ${copy.name} from ${from.logged}, so it is ours: $latest: $summary")
                RestoreResult.Restored(summary)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Diag.warn(TAG, "restoring ${copy.name} from ${from.logged} stopped part way", failure)
                RestoreResult.Failed("${copy.name} was read, but restoring it stopped part way: ${failure.told()}")
            }
        }

    suspend fun restoreThenUse(location: BackupLocation): FirstRestore {
        val drive = open(location)
        val there = runCatching { withContext(Dispatchers.IO) { drive.listWhole() } }.orCancelled().getOrElse {
            Diag.warn(TAG, "restore at launch: could not look in ${drive.logged}: ${it.told()}")
            return RestoreResult.Failed(couldNotLook(it.told()))
        }.map { it to drive }.filter { (copy, _) -> copy.name.isCurrentName() || copy.name.isKeptName() }
            .sortedWith(NEWEST_FIRST_KEPT_LAST)
        val newest = there.firstOrNull { it.first.name == LATEST } ?: there.firstOrNull()
        if (newest == null) {
            Diag.log(TAG, "restore at launch: ${drive.logged} was read and holds no backup")
            return FirstRestore.NothingThere
        }
        return restore(newest.first, drive, location).also {
            if (it is RestoreResult.Restored) {
                locations.makeOurs(location)
                chose(location)
            } else {
                Diag.warn(TAG, "restore at launch failed: ${drive.logged} is not set up and nothing is written there")
            }
        }
    }

    fun chose(location: BackupLocation, startingFresh: Boolean = false) {
        if (startingFresh) locations.makeNotOurs(location)
        locations.set(location)
        mutablePlace.value = location.place
        mutableStatus.value = DriveBackupStatus.Waiting
        Diag.log(
            TAG,
            "backups now go to a $location, only on this phone: ${location.place.onlyOnThisPhone}, " +
                "starting fresh: $startingFresh",
        )
    }

    fun turnOff() {
        locations.set(null)
        mutablePlace.value = null
        mutableStatus.value = DriveBackupStatus.NotSetUp
        Diag.log(TAG, "Drive backup turned off")
    }

    private suspend fun prune(folder: BackupFolder) {
        folder.list().filter { it.name.isDailyName() }.sortedByDescending { it.name }.drop(KEEP_DAILY).forEach {
            folder.delete(it.name)
            Diag.log(TAG, "removed the old daily copy ${it.name} from ${folder.logged}")
        }
    }

    companion object {
        const val LATEST = "totum-backup-latest.json"
        const val KEEP_DAILY = 7
        private const val TAG = "backup"
        private const val PREFIX = "totum-backup-"
        private const val KEPT_PREFIX = "totum-backup-kept-"
        private const val SUFFIX = ".json"

        fun dailyName(day: LocalDate): String = "totum-backup-$day.json"

        private fun <T> Result<T>.orCancelled(): Result<T> = onFailure { if (it is CancellationException) throw it }

        private fun Throwable.told() = BackupPlace.withoutAddresses(toString())

        private val NEWEST_FIRST_KEPT_LAST = compareBy<Pair<BackupCopy, BackupFolder>> { it.first.name.isKeptName() }
            .thenByDescending { it.first.modifiedAtMs }

        private fun couldNotLook(why: String) = "the backups there could not be listed: $why"

        private fun keptNames(name: String, day: LocalDate): Sequence<String> {
            val which = if (name == LATEST) "$day-latest" else name.removePrefix(PREFIX).removeSuffix(SUFFIX)
            return generateSequence(1) { it + 1 }
                .map { if (it == 1) "$KEPT_PREFIX$which$SUFFIX" else "$KEPT_PREFIX$which-$it$SUFFIX" }
        }

        private fun String.isCurrentName() = this == LATEST || isDailyName()

        private fun String.isKeptName() = startsWith(KEPT_PREFIX) && endsWith(SUFFIX)

        private fun String.isDailyName() = matches(Regex("""totum-backup-\d{4}-\d{2}-\d{2}\.json"""))
    }
}
