package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.filing.LibraryFiler
import com.dewijones92.totum.cli.serve.filing.MoveJournal
import com.dewijones92.totum.cli.serve.filing.YOUTUBE_FROM
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.torrent.TorrentPlayables
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.PlayHandle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.io.File
import java.io.IOException

internal class CatchUp(
    private val store: JsonDownloadStore,
    private val downloadDir: File,
    private val filer: LibraryFiler?,
    private val journal: MoveJournal?,
    private val places: FiledPlaces,
) {
    suspend fun run(records: Flow<List<DownloadRecord>>, scope: CoroutineScope) {
        relocateMoved(records.first())
        finishFilings(records.first(), scope)
        replayJournal(records.first())
        findLostFilings(records.first())
    }

    private suspend fun relocateMoved(records: List<DownloadRecord>) {
        records.forEach { record ->
            val path = (record.state as? DownloadState.Downloaded)?.localPath ?: return@forEach
            val here = File(downloadDir, File(path).name)
            if (!File(path).isFile && here.isFile) {
                val id = record.item.item.id.value
                attempt("pointing record $id at ${here.path}, where it is now, not $path") {
                    store.relocate(record.item.item.id, here.path)
                    Diag.log("filing", "record $id pointed at $path; it is at ${here.path}")
                }
            }
        }
    }

    private suspend fun replayJournal(records: List<DownloadRecord>) {
        val moves = journal?.pending().orEmpty()
        if (journal == null || moves.isEmpty()) return
        val moved = moves.associate { (from, to) -> canonical(from) to to }
        var repointed = 0
        records.forEach { record ->
            val path = (record.state as? DownloadState.Downloaded)?.localPath ?: return@forEach
            val now = moved[canonical(path)] ?: return@forEach
            val id = record.item.item.id.value
            attempt("pointing record $id at $now after a library tidy-up, not $path") {
                store.relocate(record.item.item.id, now, "moved by library tidy-shows from $path")
                repointed++
                Diag.log("filing", "dewidebug record $id pointed at $path; a library tidy-up moved it to $now")
            }
        }
        Diag.log(
            "filing",
            "dewidebug replayed ${moves.size} library move(s) from the journal: $repointed of ${records.size} " +
                "record(s) pointed at a moved file and now follow it",
        )
        journal.settle()
    }

    private suspend fun finishFilings(records: List<DownloadRecord>, scope: CoroutineScope) {
        places.unfinished().forEach { (fromPath, toPath) ->
            val from = File(fromPath)
            val to = File(toPath)
            val held = records.filter { it.localPath?.let(::canonical) == canonical(fromPath) }
            Diag.log(
                "filing",
                "dewidebug the last run stopped while filing $from to $to " +
                    "[from=${from.isFile} to=${to.isFile} records=${held.size}]",
            )
            when {
                held.isEmpty() || from.isFile -> places.forget(from)
                to.isFile -> {
                    val ids = held.mapTo(LinkedHashSet()) { it.item.item.id }
                    places.save(ids, from, to, "filed before a restart", scope)
                }
                else -> Diag.warn("filing", "dewidebug neither $from nor $to is there, so the note of it is kept")
            }
        }
    }

    private suspend fun findLostFilings(records: List<DownloadRecord>) {
        val home = downloadDir.canonicalFile
        val lost = records.filter { record ->
            val done = record.state as? DownloadState.Downloaded
            done != null && record.isFileable(done) &&
                File(done.localPath).let { !it.isFile && it.canonicalFile.parentFile == home }
        }
        if (lost.isEmpty() || filer == null) return
        val held = records.mapNotNull { it.localPath?.let(::canonical) }.toMutableSet()
        val search = filer.lost()
        lost.forEach { record ->
            val id = record.item.item.id
            val from = File((record.state as DownloadState.Downloaded).localPath)
            val found = search.find(record.filedName(from), record.filedFrom(), record.downloadedAt, held)
            if (found == null) return@forEach
            held += found.canonicalPath
            attempt("pointing record ${id.value} at ${found.path}, where it was filed") {
                store.relocate(id, found.path, "found where it was filed before its place was saved")
                Diag.log("filing", "dewidebug record ${id.value} pointed at the missing $from; it is at ${found.path}")
            }
        }
    }
}

internal val DownloadRecord.localPath: String? get() = (state as? DownloadState.Downloaded)?.localPath

internal fun canonical(path: String): String = runCatching { File(path).canonicalPath }.getOrDefault(path)

private val DownloadRecord.isTorrentFile: Boolean get() = item.item.sourceId == TorrentPlayables.SOURCE

internal fun DownloadRecord.isFileable(done: DownloadState.Downloaded): Boolean =
    !done.audioOnly && (isTorrentFile || item.handle is PlayHandle.Video)

internal fun DownloadRecord.filedName(file: File): String =
    if (isTorrentFile) torrentFileName(item) else "${item.item.title}.${file.extension}"

internal fun DownloadRecord.filedFrom(): String? =
    if (isTorrentFile) item.item.author else "$YOUTUBE_FROM ${item.item.author ?: "unknown"}"

internal suspend fun attempt(what: String, action: suspend () -> Unit) {
    try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failed: IOException) {
        Diag.warn("filing", "$what failed, so filing carries on with the next one", failed)
    }
}
