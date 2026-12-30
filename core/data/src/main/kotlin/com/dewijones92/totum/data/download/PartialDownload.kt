package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import java.io.File
import java.io.IOException

/**
 * Where a part-fetched download lives until it is whole.
 *
 * One function rather than a string spelled out at each site, because three places have to agree
 * about it — the strategy that writes it, and cancel/delete, which have to take it away. A
 * `.part` nobody deletes is invisible bytes: no record points at it, so nothing in the app can
 * ever show it or remove it, and it would be resumed by a download that had moved on.
 */
internal fun File.partialDownload(): File = File("$path.part")

internal fun File.originFile(): File = File("$path$ORIGIN_SUFFIX")

internal const val ORIGIN_SUFFIX: String = ".origin"

internal fun File.dropPartialDownload() {
    val partial = partialDownload()
    partial.delete()
    partial.originFile().delete()
    partial.homeMark().delete()
}

private fun File.homeMark(): File = File("$path.home")

internal fun File.notePartIsFromHome(asked: AskedHeight?) {
    try {
        partialDownload().homeMark().writeText("${asked?.most}")
    } catch (e: IOException) {
        Diag.warn("download", "dewidebug $name: could not note that its part is from home", e)
    }
}

internal fun File.partIsFromHomeFor(asked: AskedHeight?): Boolean {
    val mark = partialDownload().homeMark()
    if (asked?.firm != false || partialDownload().length() == 0L || !mark.exists()) return false
    return try {
        mark.readText() == "${asked.most}"
    } catch (e: IOException) {
        Diag.warn("download", "dewidebug $name: could not read whether its part is from home", e)
        false
    }
}

internal fun File.engineWorkDir(): File = File(parentFile, "$nameWithoutExtension.part")

internal const val STREAMS_SUFFIX: String = ".parts"

internal fun File.keptStreamsDir(): File =
    File(parentFile, name.substringBefore(UPGRADE_MARK).removeSuffix(MEDIA_SUFFIX) + STREAMS_SUFFIX)

public fun File.bytesWithItsKeptParts(): Long = length() + keptStreamsDir().sizeOfTree()

internal fun File.dropIfOutlived(nowMs: Long): Boolean {
    if (!exists()) return false
    val size = sizeOfTree()
    val idleMs = nowMs - newestModifiedMs()
    if (idleMs <= KEPT_FOR_MS && size <= MAX_KEPT_BYTES) return false
    Diag.warn(
        "download",
        "$name dropping ${size}B kept from an earlier attempt: untouched for ${idleMs / MS_PER_HOUR}h " +
            "(limit ${KEPT_FOR_MS / MS_PER_HOUR}h), cap ${MAX_KEPT_BYTES}B",
    )
    deleteRecursively()
    return true
}

private const val MS_PER_HOUR = 3_600_000L
private const val KEPT_FOR_MS = 7 * 24 * MS_PER_HOUR
private const val MAX_KEPT_BYTES = 8L * 1024 * 1024 * 1024

/** Drops what a plain fetch wrote, and leaves the parts yt-dlp keeps for the same item. */
internal fun File.scrubPlainFetch(): Long {
    val bytes = length() + partialDownload().length()
    delete()
    dropPartialDownload()
    return bytes
}

internal fun File.scrub(streamsToo: Boolean = true): Long {
    val streams = keptStreamsDir().takeIf { streamsToo }
    val bytes = (takeIf { it.exists() }?.length() ?: 0) +
        (partialDownload().takeIf { it.exists() }?.length() ?: 0) +
        engineWorkDir().sizeOfTree() + (streams?.sizeOfTree() ?: 0)
    delete()
    dropPartialDownload()
    engineWorkDir().deleteRecursively()
    streams?.deleteRecursively()
    return bytes
}

internal fun File.newestModifiedMs(): Long =
    if (!exists()) 0L else walkTopDown().filter { it.isFile }.maxOfOrNull { it.lastModified() } ?: lastModified()

internal fun File.sizeOfTree(): Long = if (!exists()) 0L else walkTopDown().filter { it.isFile }.sumOf { it.length() }
