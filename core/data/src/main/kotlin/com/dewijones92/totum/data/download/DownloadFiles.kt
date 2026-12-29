package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.STREAM_COPY_SUFFIX
import kotlinx.coroutines.flow.first
import java.io.File

/** Which files on the disk belong to an item, and which of them may be deleted. It decides nothing about downloads. */
internal class DownloadFiles(
    private val downloadDir: File,
    private val store: DownloadStore,
    private val mayDelete: suspend (MediaItemId, File) -> Boolean,
) {
    suspend fun deleteIfOurs(id: MediaItemId, file: File) {
        val inOurFolder = file.absoluteFile.parentFile == downloadDir.absoluteFile
        if (inOurFolder && claimedPaths(except = id).contains(file.absolutePath)) {
            Diag.warn(
                "download",
                "dewidebug ${id.value}: ${file.name} is also the file another item's record points at; " +
                    "its record goes but the file stays",
            )
            return
        }
        if (mayDelete(id, file)) file.delete()
    }

    private suspend fun claimedPaths(except: MediaItemId): Set<String> =
        store.observeAll().first()
            .filterKeys { it != except }
            .values.filterIsInstance<DownloadState.Downloaded>()
            .mapTo(mutableSetOf()) { File(it.localPath).absolutePath }

    /**
     * Every name this item's files could have, new and pre-ADR 226, minus any file another item's record
     * holds: with the old hash-code names two ids could share a leftover, and deleting one must not take the
     * other's file.
     */
    suspend fun leftoversOf(id: MediaItemId): List<File> {
        val claimed = claimedPaths(except = id)
        val names = listOf(
            DownloadFileNames.current(id),
            DownloadFileNames.currentUpgrade(id),
            DownloadFileNames.legacy(id),
            DownloadFileNames.legacyUpgrade(id),
        )
        return names.map { File(downloadDir, it) }.filter { file ->
            (file.absolutePath !in claimed).also { free ->
                if (!free) {
                    Diag.warn(
                        "download",
                        "dewidebug ${id.value}: left ${file.name} alone, another item's record holds it"
                    )
                }
            }
        }
    }

    /** What the app was still writing when it stopped, of a file sent in or a stream copied out. */
    fun clearHalfFiles() {
        clear(INCOMING_SUFFIX) { "a file being sent in when the process stopped left $it; cleared" }
        clear(STREAM_COPY_SUFFIX) { "dewidebug a stream being copied out when the app stopped left $it; cleared" }
    }

    private fun clear(suffix: String, said: (String) -> String) {
        downloadDir.listFiles { file -> file.name.endsWith(suffix) }?.forEach { half ->
            Diag.warn("download", said(half.name))
            half.delete()
        }
    }

    fun finalFile(id: MediaItemId, held: DownloadState.Downloaded?): File {
        val own = held?.let { File(it.localPath) }?.takeIf { it.isOurMediaFile() }
        return own ?: File(downloadDir, DownloadFileNames.current(id))
    }

    private fun File.isOurMediaFile(): Boolean =
        absoluteFile.parentFile == downloadDir.absoluteFile && name.endsWith(MEDIA_SUFFIX) &&
            !name.endsWith(UPGRADE_SUFFIX)
}
