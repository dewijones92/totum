package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.filing.LibraryLookup
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.domain.isJellyfin
import java.io.File
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/**
 * The one judgement of a library file that is not where its record says: has it gone, or is the disk away (ADR 208)?
 * A file counts as gone only under a library folder that is really there, and after two minutes of being missed.
 */
internal class MissingFiles(private val lookup: LibraryLookup?) {

    sealed interface Verdict {
        data class DiskAway(val root: File, val problem: String) : Verdict
        data class JustMissed(val waitedMs: Long) : Verdict
        data class Gone(val waitedMs: Long) : Verdict
    }

    private val missedSince = ConcurrentHashMap<String, Long>()

    fun inLibrary(file: File): Boolean = rootOf(file) != null

    private fun rootOf(file: File): File? = lookup?.rootOf(file)

    /** With [note] false nothing is remembered, so asking cannot change what a later sweep decides. */
    fun judge(id: String, file: File, now: Long, note: Boolean = true): Verdict {
        val away = rootOf(file)?.let { root -> problemWith(root)?.let { Verdict.DiskAway(root, it) } }
        if (away != null) {
            if (note) missedSince.remove(id)
            return away
        }
        val first = if (note) missedSince.getOrPut(id) { now } else missedSince[id] ?: now
        val waited = now - first
        return if (waited < FORGET_AFTER_MISSING_MS) Verdict.JustMissed(waited) else Verdict.Gone(waited)
    }

    /**
     * [judge] for somebody who is asking for [asked] again, where a wrong "gone" fetches a film the Pi still has. A
     * film filed while the disk was away sits on the empty mount point and makes it look healthy, so one of the films
     * filed before this one has to be there too; the others will do only when none is older.
     */
    fun judgeForAnAsk(asked: DownloadRecord, file: File, now: Long, records: List<DownloadRecord>): Verdict {
        val verdict = judge(asked.item.item.id.value, file, now, note = !asked.item.item.isJellyfin)
        val root = rootOf(file)
        if (verdict !is Verdict.Gone || root == null) return verdict
        val others = records.filter { it.item.item.id != asked.item.item.id }
            .mapNotNull { other -> other.localPath?.let { other to File(it) } }
            .filter { (_, held) -> rootOf(held) == root && held.canonicalPath != file.canonicalPath }
        val older = others.filter { (other, _) -> other.landedAt() <= asked.landedAt() }
        val vouching = older.ifEmpty { others }.map { it.second }
        val vouched = vouching.isEmpty() || vouching.any { it.isFile }
        return if (vouched) verdict else Verdict.DiskAway(root, "holds none of the ${vouching.size} film(s) it should")
    }

    fun keepOnly(ids: Set<String>) {
        missedSince.keys.retainAll(ids)
    }

    fun settled(id: String) {
        missedSince.remove(id)
    }

    private fun DownloadRecord.landedAt(): Instant = downloadedAt ?: Instant.MIN

    private fun problemWith(root: File): String? = when {
        !root.isDirectory -> "is not a folder"
        else -> when (root.list()?.size) {
            null -> "cannot be listed"
            0 -> "is empty"
            else -> null
        }
    }

    companion object {
        const val FORGET_AFTER_MISSING_MS = 120_000L
    }
}
