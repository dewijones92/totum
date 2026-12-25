package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.filing.LibraryFiler
import com.dewijones92.totum.cli.serve.filing.MkvRemux
import com.dewijones92.totum.cli.serve.filing.MoveJournal
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.playback.cast.EmbeddedSubtitles
import com.dewijones92.totum.playback.cast.MediaTools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

internal class HomeFiling(
    private val store: JsonDownloadStore,
    private val downloadDir: File,
    private val filer: LibraryFiler?,
    private val mediaTools: MediaTools? = null,
    private val journal: MoveJournal? = null,
    filings: MoveJournal? = null,
) {
    private val places = FiledPlaces(store, filings)
    private val filing = Mutex()
    private val subtitlePrep = Mutex()
    private val tried: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val inHand: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val warmed: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun start(scope: CoroutineScope, records: Flow<List<DownloadRecord>>) {
        scope.launch {
            clearHalfRemuxes()
            CatchUp(store, downloadDir, filer, journal, places).run(records, scope)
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

    private fun handle(records: List<DownloadRecord>, scope: CoroutineScope) {
        val home = downloadDir.canonicalFile
        val waitingToBeFiled = HashSet<String>()
        records.forEach { record ->
            val done = record.state as? DownloadState.Downloaded ?: return@forEach
            if (!record.isFileable(done)) return@forEach
            val item = record.item
            val file = File(done.localPath)
            val activeFiler = filer
            val fresh = activeFiler != null && file.canonicalFile.parentFile == home
            if (!fresh) {
                if (item.item.id.value !in inHand) warmSubtitles(file, scope)
                return@forEach
            }
            waitingToBeFiled += item.item.id.value
            if (!file.isFile && places.isSaving(item.item.id)) return@forEach
            if (!tried.add(item.item.id.value)) return@forEach
            inHand += item.item.id.value
            scope.launch { fileOne(record, file, activeFiler, scope) }
        }
        forgetWhatIsNoLongerWaiting(waitingToBeFiled)
    }

    private suspend fun fileOne(record: DownloadRecord, file: File, filer: LibraryFiler, scope: CoroutineScope) {
        val id = record.item.item.id
        val name = record.filedName(file)
        var ready: File? = null
        try {
            attempt("filing ${id.value} as $name") {
                filing.withLock {
                    val outcome = filer.file(file, name, record.filedFrom(), Follower(id, scope))
                    ready = whereItIs(id, file, outcome)
                }
            }
        } finally {
            inHand -= id.value
        }
        ready?.let { warmSubtitles(it, scope) }
    }

    private inner class Follower(
        private val id: MediaItemId,
        private val scope: CoroutineScope,
    ) : LibraryFiler.Following {
        override fun starting(from: File, to: File) {
            places.starting(from, to)
        }

        override suspend fun landed(from: File, moved: LibraryFiler.Outcome.Moved) =
            places.save(setOf(id), from, moved.file, moved.note, scope)
    }

    private suspend fun whereItIs(id: MediaItemId, file: File, outcome: LibraryFiler.Outcome): File = when (outcome) {
        is LibraryFiler.Outcome.Moved -> outcome.file
        is LibraryFiler.Outcome.Left -> {
            if (file.isFile) places.forget(file)
            store.relocate(id, file.path, "left where it was: ${outcome.why}")
            file
        }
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
}

internal fun torrentFileName(item: PlayableItem): String {
    val segment = item.item.mediaUrl?.value?.substringAfter("/stream/", "")?.substringBefore('?').orEmpty()
    val decoded = runCatching { URLDecoder.decode(segment.replace("+", "%2B"), Charsets.UTF_8) }.getOrDefault(segment)
    return decoded.substringAfterLast('/').ifBlank { item.item.title }
}
