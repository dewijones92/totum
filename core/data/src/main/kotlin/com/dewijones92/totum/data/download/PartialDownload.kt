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

internal fun File.scrub(): Long {
    val bytes = (takeIf { it.exists() }?.length() ?: 0) +
        (partialDownload().takeIf { it.exists() }?.length() ?: 0) +
        engineWorkDir().sizeOfTree()
    delete()
    dropPartialDownload()
    engineWorkDir().deleteRecursively()
    return bytes
}

internal fun File.newestModifiedMs(): Long =
    if (!exists()) 0L else walkTopDown().filter { it.isFile }.maxOfOrNull { it.lastModified() } ?: lastModified()

internal fun File.sizeOfTree(): Long = if (!exists()) 0L else walkTopDown().filter { it.isFile }.sumOf { it.length() }
