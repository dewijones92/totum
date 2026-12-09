package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.filing.LibraryFiler
import com.dewijones92.totum.cli.serve.filing.MkvRemux
import com.dewijones92.totum.cli.serve.filing.YOUTUBE_FROM
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.torrent.TorrentPlayables
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.playback.cast.EmbeddedSubtitles
import com.dewijones92.totum.playback.cast.MediaTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

internal class HomeFiling(
    private val store: JsonDownloadStore,
    private val downloadDir: File,
    private val filer: LibraryFiler?,
    private val mediaTools: MediaTools? = null,
) {
    private val filing = Mutex()
    private val subtitlePrep = Mutex()
    private val tried: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val warmed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun start(scope: CoroutineScope, records: Flow<List<DownloadRecord>>) {
        scope.launch {
            clearHalfRemuxes()
            relocateMoved(records.first())
            if (filer == null) {
                Diag.log("filing", "no library configured, so finished torrents and videos stay in ${downloadDir.path}")
            }
            if (filer == null && mediaTools == null) return@launch
            records.collect { handle(it, scope) }
        }
    }

    private fun clearHalfRemuxes() {
        downloadDir.listFiles { file -> file.name.endsWith(MkvRemux.PART_SUFFIX) }?.forEach { half ->
            Diag.warn("filing", "a remux the process stopped during left ${half.name}; cleared")
            half.delete()
        }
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

    private fun handle(records: List<DownloadRecord>, scope: CoroutineScope) {
        val home = downloadDir.canonicalFile
        val waitingToBeFiled = HashSet<String>()
        records.forEach { record ->
            val done = record.state as? DownloadState.Downloaded ?: return@forEach
            if (done.audioOnly) return@forEach
            val item = record.item
            val torrent = item.item.sourceId == TorrentPlayables.SOURCE
            val youTube = item.handle is PlayHandle.Video
            if (!torrent && !youTube) return@forEach
            val file = File(done.localPath)
            val activeFiler = filer
            val fresh = activeFiler != null && file.canonicalFile.parentFile == home
            if (!fresh) {
                warmSubtitles(file, scope)
                return@forEach
            }
            waitingToBeFiled += item.item.id.value
            if (!tried.add(item.item.id.value)) return@forEach
            val name = if (torrent) torrentFileName(item) else "${item.item.title}.${file.extension}"
            val from = if (torrent) item.item.author else "$YOUTUBE_FROM ${item.item.author ?: "unknown"}"
            scope.launch {
                var ready: File? = null
                attempt("filing ${item.item.id.value} as $name") {
                    filing.withLock {
                        val outcome = activeFiler.file(file, name, from)
                        ready = if (outcome is LibraryFiler.Outcome.Moved) {
                            store.relocate(item.item.id, outcome.file.path)
                            outcome.file
                        } else {
                            file
                        }
                    }
                }
                ready?.let { warmSubtitles(it, scope) }
            }
        }
        forgetWhatIsNoLongerWaiting(waitingToBeFiled)
    }

    private fun forgetWhatIsNoLongerWaiting(waitingToBeFiled: Set<String>) {
        val forgotten = tried.filterNot { it in waitingToBeFiled }
        if (forgotten.isEmpty()) return
        tried.removeAll(forgotten.toSet())
        Diag.log(
            "filing",
            "dewidebug ${forgotten.size} item(s) no longer sit unfiled in the download folder, so a " +
                "later download of them will be offered to the filer again: ${forgotten.joinToString()}",
        )
    }

    private fun warmSubtitles(file: File, scope: CoroutineScope) {
        val tools = mediaTools ?: return
        if (!file.isFile || !EmbeddedSubtitles.supports(file)) return
        val key = file.canonicalPath
        if (EmbeddedSubtitles.isDone(tools, file) || !warmed.add(key)) return
        scope.launch(Dispatchers.IO) {
            subtitlePrep.withLock {
                if (!file.isFile || EmbeddedSubtitles.isDone(tools, file)) return@withLock
                Diag.log(
                    "subtitles",
                    "dewidebug pre-extracting embedded subtitles for ${file.name} for TV casting " +
                        "[bytes=${file.length()}]",
                )
                EmbeddedSubtitles.prepare(tools, file)
            }
        }
    }

    private suspend fun attempt(what: String, action: suspend () -> Unit) {
        try {
            action()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failed: IOException) {
            Diag.warn("filing", "$what failed, so filing carries on with the next one", failed)
        }
    }
}

internal fun torrentFileName(item: PlayableItem): String {
    val segment = item.item.mediaUrl?.value?.substringAfter("/stream/", "")?.substringBefore('?').orEmpty()
    val decoded = runCatching { URLDecoder.decode(segment.replace("+", "%2B"), Charsets.UTF_8) }.getOrDefault(segment)
    return decoded.substringAfterLast('/').ifBlank { item.item.title }
}
