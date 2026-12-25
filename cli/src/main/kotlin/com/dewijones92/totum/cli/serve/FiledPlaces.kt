package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.filing.MoveJournal
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.download.untilWritten
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.CoroutineScope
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

    suspend fun save(id: MediaItemId, from: File, to: File, note: String, scope: CoroutineScope) {
        try {
            store.relocate(id, to.path, note)
            forget(from)
        } catch (failed: IOException) {
            Diag.warn(
                "filing",
                "dewidebug ${id.value} is at ${to.path} but that could not be saved; it is tried again, and " +
                    "filing carries on with the next one",
                failed,
            )
            saving += id
            scope.launch {
                untilWritten("where ${id.value} was filed") {
                    if (from.isFile) {
                        Diag.log("filing", "dewidebug ${id.value} was downloaded again, so ${to.path} is not its file")
                    } else {
                        store.relocate(id, to.path, note)
                    }
                }
                forget(from)
                saving -= id
            }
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
