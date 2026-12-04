package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.filing.LibraryLookup
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.download.DownloadStore
import com.dewijones92.totum.data.jellyfin.jellyfinId
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.JellyfinIds
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isJellyfin
import kotlinx.coroutines.flow.first
import java.io.File
import java.security.MessageDigest

internal class JellyfinHolds(
    private val lookup: LibraryLookup?,
    private val store: DownloadStore,
    private val downloadDir: File,
) {
    suspend fun pointAtLibrary(item: PlayableItem): Started.Accepted? {
        val id = item.item.id
        val jellyfinId = id.jellyfinId() ?: return null
        val records = store.observeRecords().first()
        val own = records.firstOrNull { it.item.item.id == id }
        if (own != null && own.state is DownloadState.Downloading) {
            log("${id.value} -> a download of it is already running, not pointed at a library file")
            return null
        }
        if (lookup == null) {
            log("${id.value} -> not checked: this Pi shares no library folder with Jellyfin")
            return null
        }
        val file = when (val found = lookup.find(jellyfinId)) {
            is LibraryLookup.Found.NotChecked -> {
                log("${id.value} -> not checked: ${found.why}, so it is downloaded as before")
                return null
            }
            is LibraryLookup.Found.OnDisk -> {
                val holder = holderOf(records, id, found.file)
                val said = holder?.let { "already held by ${it.item.item.id.value} at ${found.file.path}" }
                    ?: "Jellyfin's own file at ${found.file.path}, recorded with no copy"
                log("${id.value} -> $said (${found.sizeBytes}B)")
                found.file
            }
            is LibraryLookup.Found.Unseen -> sameSizeAndName(records, id, found) ?: run {
                log("${id.value} -> not on this Pi's disk (${found.why}), so it is downloaded as before")
                return null
            }
        }
        store.put(item, DownloadState.Downloaded(file.path, audioOnly = false), audioOnly = false)
        return Started.Accepted(id.value)
    }

    suspend fun forgetGone(records: List<DownloadRecord>): List<DownloadRecord> {
        val gone = records.filter { record ->
            val state = record.state
            record.item.item.isJellyfin && state is DownloadState.Downloaded &&
                !File(state.localPath).isInside(downloadDir) && !File(state.localPath).isFile
        }
        gone.forEach { record ->
            store.remove(record.item.item.id)
            log("${record.item.item.id.value} -> forgotten: the library file it pointed at has gone")
        }
        return records - gone.toSet()
    }

    suspend fun ownsFile(id: MediaItemId, file: File): Boolean {
        val ours = !id.value.startsWith(JellyfinIds.PREFIX) || ownedCopy(id, file)
        if (!ours) log("${id.value} -> left ${file.path} in place: it is Jellyfin's own file, not ours to delete")
        return ours
    }

    private suspend fun ownedCopy(id: MediaItemId, file: File): Boolean {
        if (!file.isInside(downloadDir)) return false
        val key = file.canonicalPath
        return store.observeRecords().first().none { record ->
            record.item.item.id != id && (record.state as? DownloadState.Downloaded)?.localPath
                ?.let { File(it).canonicalPath } == key
        }
    }

    private fun holderOf(records: List<DownloadRecord>, id: MediaItemId, file: File): DownloadRecord? =
        records.firstOrNull { record ->
            record.item.item.id != id && (record.state as? DownloadState.Downloaded)?.localPath
                ?.let { File(it).canonicalPath } == file.canonicalPath
        }

    private fun sameSizeAndName(
        records: List<DownloadRecord>,
        id: MediaItemId,
        found: LibraryLookup.Found.Unseen,
    ): File? {
        val name = found.name ?: return null
        val size = found.sizeBytes ?: return null
        val match = records.firstNotNullOfOrNull { record ->
            val file = (record.state as? DownloadState.Downloaded)?.localPath?.let(::File)
            file?.takeIf { record.item.item.id != id && it.isFile && it.name == name && it.length() == size }
                ?.let { record to it }
        } ?: return null
        val (holder, file) = match
        log("${id.value} -> already held by ${holder.item.item.id.value} at ${file.path} (same size and name)")
        return file
    }

    private fun log(message: String) = Diag.log("home", "dewidebug home dedupe: $message")

    companion object {
        private const val KEY_CHARS = 16

        fun fileKeyOf(path: String): String =
            MessageDigest.getInstance("SHA-256").digest(File(path).canonicalPath.toByteArray())
                .joinToString("") { "%02x".format(it) }.take(KEY_CHARS)

        private fun File.isInside(dir: File): Boolean = canonicalPath.startsWith(dir.canonicalPath + File.separator)
    }
}
