package com.dewijones92.totum.data.update

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.partialDownload
import java.io.File
import java.io.IOException

public class UpdateFiles(
    private val folder: () -> File,
    private val app: ReleasedApp = ReleasedApp.TOTUM,
    private val judge: (File, Release) -> ApkVerdict,
) {
    public fun apkOf(release: Release): File = File(folder(), nameOf(release))

    public fun verdictOn(release: Release): ApkVerdict? =
        apkOf(release).takeIf { it.isFile }?.let { judge(it, release) }

    public fun remember(release: Release) {
        try {
            File(folder(), nameOf(release) + CARD).writeText(release.withoutNotesAsJson())
        } catch (e: IOException) {
            Diag.warn(TAG, "dewidebug v${release.version} could not be noted; its part is not finished later", e)
        }
    }

    public fun held(): List<HeldUpdate> = folder().listFiles().orEmpty()
        .filter { it.name.endsWith(CARD) }
        .mapNotNull { card -> runCatching { releaseFrom(card.readText(), TOTUM_REPOSITORY, app) }.getOrNull() }
        .mapNotNull { release ->
            val apk = apkOf(release)
            val part = apk.partialDownload().length()
            val pieces = apk.inPieces().length()
            when {
                apk.isFile -> HeldUpdate(release, apk.length(), whole = true).takeIf { it.bytes > 0 }
                pieces > part -> heldInPieces(release, apk, pieces)
                part > 0 -> HeldUpdate(release, part, whole = false)
                else -> null
            }
        }

    /** Without its note nobody knows what of it was fetched, so it is no reason to finish it first. */
    private fun heldInPieces(release: Release, apk: File, bytes: Long): HeldUpdate {
        val note = runCatching { apk.inPieces().noteBeside().readText() }.getOrNull()
        val (fetched, toFetch) = note?.let { fetchedOf(it, bytes) } ?: (0L to null)
        return HeldUpdate(release, bytes, whole = false, fetched, toFetch)
    }

    /** How many bytes too few are free to fetch [release]. Zero when there is room, or when nobody knows its size. */
    public fun missingRoomFor(release: Release): Long {
        val size = release.apk?.sizeBytes ?: return 0
        val here = held().firstOrNull { it.release.version == release.version }?.bytes ?: 0
        return (size - here - folder().usableSpace).coerceAtLeast(0)
    }

    public fun keepOnly(kept: List<Release>) {
        val names = kept.map(::nameOf)
        val removed = folder().listFiles().orEmpty()
            .filter { file -> names.none { file.name == it || file.name.startsWith("$it.") } }
            .map { it to it.length() }
            .filter { (file, _) -> file.delete() }
        if (removed.isNotEmpty()) {
            Diag.log(
                TAG,
                "tidy: removed ${removed.joinToString { (file, bytes) -> "${file.name} (${bytes}B)" }}; " +
                    "kept ${names.ifEmpty { listOf("nothing") }.joinToString()}",
            )
        }
    }

    private fun nameOf(release: Release) = app.fileOf(release.version)

    private companion object {
        const val TAG = "update"
        const val CARD = ".json"
    }
}
