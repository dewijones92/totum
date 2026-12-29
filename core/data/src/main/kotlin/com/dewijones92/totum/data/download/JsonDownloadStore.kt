package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.keepAsideUnreadable
import com.dewijones92.totum.common.writeTextReplacing
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.canonicalItemId
import com.dewijones92.totum.domain.fillingSilenceFrom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.time.Instant

/**
 * The Pi's download list, one JSON file replaced whole.
 *
 * A change of state, path, item or request is on the disk before it is published. Bytes moving on in a
 * download that is already running are not worth that: a restart asks again from the part file and never
 * reads them, so they are published at once and written with the next real change, or every 30 seconds.
 *
 * Whoever reads waits for a change in hand: between the disk and the memory the two say different things.
 */
@Suppress("TooManyFunctions")
public class JsonDownloadStore(
    private val file: File,
    private val keepAside: (File, String, String) -> File? = { unreadable, tag, why ->
        unreadable.keepAsideUnreadable(tag, why)
    },
    private val writeList: (File, String) -> Unit = { list, text -> list.writeTextReplacing(text, durable = true) },
    private val now: () -> Instant = Instant::now,
) : DownloadStore {

    @Serializable
    private data class Row(
        val item: BackupItem,
        val state: String,
        val audioOnly: Boolean,
        val landedAudioOnly: Boolean? = null,
        val bytes: Long = 0,
        val totalBytes: Long? = null,
        val path: String? = null,
        val reason: String? = null,
        val downloadedAtMs: Long? = null,
        val openedAtMs: Long? = null,
        val queuedAtMs: Long? = null,
        val height: Int? = null,
        val filing: String? = null,
    )

    private val lock = Mutex()

    @Volatile
    private var onlyCopyOfUnreadable = false
    private var writesSkipped = 0
    private var writtenAtMs: Long? = null
    private var writes = 0L
    private var progressHeld = 0L
    private val rows = MutableStateFlow(load())
    private val settledRows: Flow<List<Row>> = rows.onStart { settled() }

    override suspend fun learnFacts(resolved: MediaItem): Unit = change { all ->
        all.map { row ->
            if (row.item.itemId != resolved.id.value) return@map row
            val held = row.playable() ?: return@map row
            val filled = held.item.fillingSilenceFrom(resolved)
            if (filled === held.item) row else row.copy(item = held.copy(item = filled).toBackup())
        }
    }

    override fun observeAll(): Flow<Map<MediaItemId, DownloadState>> =
        settledRows.map { all -> all.mapNotNull { row -> row.playable()?.let { it.item.id to row.state() } }.toMap() }

    override fun observeDownloaded(): Flow<List<DownloadedMedia>> = settledRows.map { all ->
        all.mapNotNull { row ->
            val playable = row.playable() ?: return@mapNotNull null
            val done = row.state() as? DownloadState.Downloaded ?: return@mapNotNull null
            DownloadedMedia(
                playable,
                done.localPath,
                done.audioOnly,
                downloadedAt = row.downloadedAtMs?.let(Instant::ofEpochMilli),
                openedAt = row.openedAtMs?.let(Instant::ofEpochMilli),
                height = done.height,
            )
        }
    }

    override fun observeRecords(): Flow<List<DownloadRecord>> =
        settledRows.map { all ->
            all.mapNotNull { row ->
                row.playable()?.let {
                    DownloadRecord(
                        it,
                        row.state(),
                        queuedAt = row.queuedAtMs?.let(Instant::ofEpochMilli),
                        downloadedAt = row.downloadedAtMs?.let(Instant::ofEpochMilli),
                    )
                }
            }
        }

    override suspend fun put(item: PlayableItem, state: DownloadState, audioOnly: Boolean): Unit = commit { all ->
        val earlier = all.firstOrNull { it.item.itemId == item.item.id.value }
        val stamped = now().toEpochMilli()
        val queuedAtMs = if (earlier == null) stamped else earlier.queuedAtMs
        val row = Row(
            item.toBackup(),
            state = state.kind(),
            audioOnly = audioOnly,
            landedAudioOnly = (state as? DownloadState.Downloaded)?.audioOnly,
            bytes = (state as? DownloadState.Downloading)?.downloadedBytes ?: 0,
            totalBytes = (state as? DownloadState.Downloading)?.totalBytes,
            path = (state as? DownloadState.Downloaded)?.localPath,
            reason = (state as? DownloadState.Failed)?.reason,
            downloadedAtMs = if (state is DownloadState.Downloaded) stamped else earlier?.downloadedAtMs,
            openedAtMs = earlier?.openedAtMs,
            queuedAtMs = queuedAtMs,
            height = (state as? DownloadState.Downloaded)?.height,
            filing = earlier?.filing.takeIf { state is DownloadState.Downloaded },
        )
        if (earlier == null) {
            Diag.log("download", "dewidebug ${item.item.id.value} queued at $stamped (state ${state.kind()})")
        }
        if (state is DownloadState.Downloaded && earlier?.state != DOWNLOADED) {
            Diag.log(
                "download",
                "dewidebug ${item.item.id.value} finished at $stamped; queued at ${queuedAtMs ?: "an unrecorded time"}",
            )
        }
        if (state is DownloadState.Downloaded && state.audioOnly != audioOnly) {
            Diag.log(
                "download",
                "dewidebug ${item.item.id.value} landed as a ${if (state.audioOnly) "sound" else "full"} copy though " +
                    "a ${if (audioOnly) "sound" else "full"} copy was asked for; " +
                    "the copy that landed is what it reads as",
            )
        }
        Edit(
            all.filterNot { it.item.itemId == row.item.itemId } + row,
            onlyProgress = earlier != null && row.isProgressOf(earlier),
        )
    }

    private fun Row.isProgressOf(earlier: Row): Boolean = state == DOWNLOADING &&
        copy(bytes = earlier.bytes, totalBytes = earlier.totalBytes) == earlier

    private suspend fun settled(): List<Row> = lock.withLock { rows.value }

    override suspend fun get(id: MediaItemId): DownloadState = settled().stateOf(id)

    private fun List<Row>.stateOf(id: MediaItemId): DownloadState =
        firstOrNull { it.item.itemId == id.value }?.state() ?: DownloadState.NotDownloaded

    override suspend fun request(id: MediaItemId): DownloadRequest? =
        settled().firstOrNull { it.item.itemId == id.value }?.let { row ->
            row.playable()?.let { DownloadRequest(it, row.audioOnly) }
        }

    /** Whether there is a row at all, also one whose item cannot be read, or that was written under an older id. */
    public suspend fun knows(id: MediaItemId): Boolean =
        settled().any { it.item.itemId == id.value || canonicalItemId(it.item.itemId) == id.value }

    override suspend fun remove(id: MediaItemId): DownloadState {
        var was: DownloadState = DownloadState.NotDownloaded
        change { all ->
            was = all.stateOf(id)
            all.filterNot { it.item.itemId == id.value }
        }
        return was
    }

    override suspend fun noteOpened(id: MediaItemId): Boolean {
        var found = false
        change { all ->
            all.map { row ->
                if (row.item.itemId == id.value) {
                    found = true
                    row.copy(openedAtMs = now().toEpochMilli())
                } else {
                    row
                }
            }
        }
        return found
    }

    public suspend fun relocate(id: MediaItemId, path: String, filing: String? = null): Unit = change { all ->
        all.map { row ->
            if (row.item.itemId == id.value && row.state == DOWNLOADED) {
                row.copy(path = path, filing = filing ?: row.filing)
            } else {
                row
            }
        }
    }

    override suspend fun rememberSkipSegments(id: MediaItemId, segments: List<SkipSegment>): Unit = Unit

    private class Edit(val rows: List<Row>, val onlyProgress: Boolean = false)

    private suspend fun change(edit: (List<Row>) -> List<Row>) = commit { Edit(edit(it)) }

    private suspend fun commit(edit: (List<Row>) -> Edit) = lock.withLock {
        val made = edit(rows.value)
        when {
            made.onlyProgress && !progressIsDue() -> holdProgress()
            onlyCopyOfUnreadable -> skipWrite(made.rows.size)
            else -> write(made.rows)
        }
        rows.value = made.rows
    }

    /** A clock set back (the Pi has no battery behind its own) counts as due, or nothing would be written for hours. */
    private fun progressIsDue(): Boolean {
        val since = writtenAtMs?.let { now().toEpochMilli() - it } ?: return true
        return since !in 0 until PROGRESS_WRITE_MS
    }

    private fun holdProgress() {
        progressHeld++
        if (progressHeld % HELD_LOG_EVERY == 0L) {
            Diag.log("download", "$progressHeld progress update(s) held in memory, the list written $writes time(s)")
        }
    }

    private fun write(next: List<Row>) {
        try {
            writeList(file, JSON.encodeToString(ListSerializer(Row.serializer()), next))
            writtenAtMs = now().toEpochMilli()
            writes++
        } catch (failure: IOException) {
            Diag.warn(
                "download",
                "dewidebug the download list at $file could not be written, so the change was not applied " +
                    "(${rows.value.size} row(s) kept as they were)",
                failure,
            )
            throw failure
        }
    }

    private fun skipWrite(rowCount: Int) {
        writesSkipped++
        if (writesSkipped == 1 || writesSkipped % SKIPPED_LOG_EVERY == 0) {
            Diag.warn(
                "download",
                "dewidebug the download list at $file was NOT written: it is unreadable and could not be kept " +
                    "aside, so writing would destroy the only copy. $rowCount row(s) are held in memory only " +
                    "until the next start ($writesSkipped change(s) not written so far)",
            )
        }
    }

    private fun keepOrHold(why: String) {
        if (keepAside(file, "download", why) == null && file.exists()) {
            onlyCopyOfUnreadable = true
            Diag.warn(
                "download",
                "dewidebug the download list at $file: $why, and it could not be kept aside, so it will not " +
                    "be overwritten; changes are held in memory only until the next start",
            )
        }
    }

    private fun load(): List<Row> = if (file.exists()) loadSalvaging() else emptyList()

    private fun loadSalvaging(): List<Row> = try {
        salvageRows(JSON, Row.serializer(), file.readText()).also(::reportLoad).rows
    } catch (failure: IOException) {
        startedEmptyBecause(failure)
    } catch (failure: IllegalArgumentException) {
        startedEmptyBecause(failure)
    }

    private fun reportLoad(salvaged: SalvagedRows<Row>) {
        salvaged.dropped.forEach { gone ->
            Diag.warn(
                "download",
                "dewidebug the download list at $file: row ${gone.index} could not be read, so it is dropped " +
                    "(${gone.reason})",
            )
        }
        if (salvaged.dropped.isNotEmpty()) {
            val all = salvaged.dropped.size + salvaged.rows.size
            keepOrHold("${salvaged.dropped.size} of $all row(s) could not be read")
        }
        Diag.log("download", "dewidebug the download list at $file loaded ${salvaged.rows.size} row(s)")
    }

    private fun startedEmptyBecause(failure: Exception): List<Row> {
        Diag.warn("download", "dewidebug the download list at $file could not be read, so it starts empty", failure)
        keepOrHold("the whole list could not be read")
        return emptyList()
    }

    private fun Row.playable(): PlayableItem? = item.toPlayable()

    private fun Row.state(): DownloadState = when (state) {
        DOWNLOADING -> DownloadState.Downloading(bytes, totalBytes?.takeIf { it >= bytes })
        DOWNLOADED -> path?.let { onDisk ->
            val landed = landedAudioOnly ?: audioOnly
            DownloadState.Downloaded(onDisk, landed, height = height.takeUnless { landed })
        } ?: DownloadState.Failed("no file recorded")
        FAILED -> DownloadState.Failed(reason ?: "failed")
        else -> DownloadState.NotDownloaded
    }

    private fun DownloadState.kind(): String = when (this) {
        is DownloadState.Downloading -> DOWNLOADING
        is DownloadState.Downloaded -> DOWNLOADED
        is DownloadState.Failed -> FAILED
        DownloadState.NotDownloaded -> NOT_DOWNLOADED
    }

    private companion object {
        const val DOWNLOADING = "downloading"
        const val DOWNLOADED = "downloaded"
        const val FAILED = "failed"
        const val NOT_DOWNLOADED = "none"
        const val SKIPPED_LOG_EVERY = 100
        const val PROGRESS_WRITE_MS = 30_000L
        const val HELD_LOG_EVERY = 1_000L
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
