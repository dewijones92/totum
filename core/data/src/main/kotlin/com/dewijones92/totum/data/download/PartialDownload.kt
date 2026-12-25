package com.dewijones92.totum.data.download

import java.io.File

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
