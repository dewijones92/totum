package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.filing.MoveJournal
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.download.untilWritten
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.isJellyfin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

internal class FiledPlaces(private val store: JsonDownloadStore, private val journal: MoveJournal?) {

    private val saving: MutableSet<MediaItemId> = ConcurrentHashMap.newKeySet()

    fun isSaving(id: MediaItemId): Boolean = id in saving

    fun unfinished(): List<Pair<String, String>> = journal?.pending().orEmpty()

    fun starting(from: File, to: File) {
        journal?.note(from.path, to.path)
    }

    suspend fun save(ids: Set<MediaItemId>, from: File, to: File, note: String, scope: CoroutineScope) {
        val named = ids.joinToString { it.value }
        try {
            pointAt(ids, to, note)
            forget(from)
        } catch (failed: IOException) {
            Diag.warn(
                "filing",
                "dewidebug $named is at ${to.path} but that could not be saved; it is tried again, and " +
                    "filing carries on with the next one",
                failed,
            )
            saving += ids
            scope.launch {
                untilWritten("where $named was filed") {
                    if (from.isFile) {
                        Diag.log("filing", "dewidebug $named was downloaded again, so ${to.path} is not its file")
                    } else {
                        pointAt(ids, to, note)
                    }
                }
                forget(from)
                saving -= ids
            }
        }
    }

    private suspend fun pointAt(ids: Set<MediaItemId>, to: File, note: String) {
        forgetOlderRecordsAt(to, ids)
        ids.forEach { store.relocate(it, to.path, note) }
        if (ids.isNotEmpty() && ids.none { store.knows(it) }) dropWhatNobodyKeeps(to, ids)
    }

    /** The film was deleted while it was being moved here, so no record names the file and nobody could delete it. */
    private fun dropWhatNobodyKeeps(to: File, ids: Set<MediaItemId>) {
        val gone = to.delete()
        Diag.log(
            "filing",
            "dewidebug ${ids.joinToString { it.value }} was deleted while it was filed; " +
                "${to.path} goes too [gone=$gone]",
        )
    }

    /**
     * A film is only ever filed at a path with no file, so any other record naming [to] lost its own file earlier
     * (ADR 111). Only the row goes: the file there now belongs to [filed].
     */
    private suspend fun forgetOlderRecordsAt(to: File, filed: Set<MediaItemId>) {
        val place = canonical(to.path)
        val records = store.observeRecords().first()
        if (records.none { it.item.item.id in filed }) return
        records
            .filter { !it.item.item.isJellyfin && it.item.item.id !in filed }
            .filter { record -> record.localPath?.let(::canonical) == place }
            .forEach { older ->
                val id = older.item.item.id
                store.remove(id)
                Diag.log(
                    "filing",
                    "dewidebug record ${id.value} is forgotten: its file at ${to.path} had gone, and " +
                        "${filed.joinToString { it.value }} is filed there now [no file touched]",
                )
            }
    }

    fun forget(from: File) {
        try {
            journal?.drop(from.path)
        } catch (failed: IOException) {
            Diag.warn("filing", "dewidebug the note of filing $from could not be cleared; the next start will", failed)
        }
    }
}
