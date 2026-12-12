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
import com.dewijones92.totum.domain.fillingSilenceFrom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.time.Instant

@Suppress("TooManyFunctions")
public class JsonDownloadStore(
    private val file: File,
    private val keepAside: (File, String, String) -> File? = { unreadable, tag, why ->
        unreadable.keepAsideUnreadable(tag, why)
    },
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
    private val rows = MutableStateFlow(load())

    override suspend fun learnFacts(resolved: MediaItem): Unit = change { all ->
        all.map { row ->
            if (row.item.itemId != resolved.id.value) return@map row
            val held = row.playable() ?: return@map row
            val filled = held.item.fillingSilenceFrom(resolved)
            if (filled === held.item) row else row.copy(item = held.copy(item = filled).toBackup())
        }
    }

    override fun observeAll(): Flow<Map<MediaItemId, DownloadState>> =
        rows.map { all -> all.mapNotNull { row -> row.playable()?.let { it.item.id to row.state() } }.toMap() }

    override fun observeDownloaded(): Flow<List<DownloadedMedia>> = rows.map { all ->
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
        rows.map { all ->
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

    override suspend fun put(item: PlayableItem, state: DownloadState, audioOnly: Boolean): Unit = change { all ->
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
        all.filterNot { it.item.itemId == row.item.itemId } + row
    }

    override suspend fun get(id: MediaItemId): DownloadState =
        rows.value.firstOrNull { it.item.itemId == id.value }?.state() ?: DownloadState.NotDownloaded

    override suspend fun request(id: MediaItemId): DownloadRequest? =
        rows.value.firstOrNull { it.item.itemId == id.value }?.let { row ->
            row.playable()?.let { DownloadRequest(it, row.audioOnly) }
        }

    override suspend fun remove(id: MediaItemId): Unit = change { all -> all.filterNot { it.item.itemId == id.value } }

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

    private suspend fun change(edit: (List<Row>) -> List<Row>) = lock.withLock {
        val next = edit(rows.value)
        if (onlyCopyOfUnreadable) skipWrite(next.size) else write(next)
        rows.value = next
    }

    private fun write(next: List<Row>) {
        try {
            file.writeTextReplacing(JSON.encodeToString(ListSerializer(Row.serializer()), next), durable = true)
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
        val JSON = Json { ignoreUnknownKeys = true }
    }
}
