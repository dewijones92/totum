package com.dewijones92.totum.cli.serve.filing

import com.dewijones92.totum.common.Diag
import java.io.File
import java.time.Duration
import java.time.Instant

class LostFilings(private val library: FolderLibrary) {

    private val videos: List<Pair<Shelf, File>> by lazy {
        Shelf.entries.flatMap { shelf ->
            library.root(shelf).walkTopDown().maxDepth(DEPTH)
                .filter { it.isFile && it.extension.lowercase() in FileCheck.VIDEO }
                .map { shelf to it }
        }
    }

    fun find(name: String, from: String?, downloadedAt: Instant?, held: Set<String>): File? {
        val names = listOf(name, ShowIdentity.subjectOf(name, from))
        val fits = videos.filter { (shelf, file) ->
            file.extension.equals(name.substringAfterLast('.', ""), ignoreCase = true) &&
                file.canonicalPath !in held &&
                wasWrittenBy(file, downloadedAt) &&
                isSame(names, shelf, file)
        }
        Diag.log(
            "filing",
            "dewidebug \"$name\" is missing from the download folder and nothing says where it went: " +
                "${fits.size} of ${videos.size} library video(s) fit" +
                (if (fits.size > 1) ", too many to choose between" else ""),
        )
        return fits.singleOrNull()?.second
    }

    private fun wasWrittenBy(file: File, downloadedAt: Instant?): Boolean {
        if (downloadedAt == null) return false
        val written = Instant.ofEpochMilli(file.lastModified())
        return written in (downloadedAt - BEFORE)..(downloadedAt + AFTER)
    }

    private fun isSame(names: List<String>, shelf: Shelf, file: File): Boolean {
        val top = file.relativeTo(library.root(shelf)).path.substringBefore(File.separator)
        val same = names.filter { ShowIdentity.sameShow(it, top) }
        val episode = names.firstNotNullOfOrNull(Filing::episodeOf)
        return when (shelf) {
            Shelf.SERIES -> same.isNotEmpty() && episode != null && episode == Filing.episodeOf(file.name)
            Shelf.MOVIES -> episode == null && same.any { ShowIdentity.year(it) != null }
        }
    }

    private companion object {
        const val DEPTH = 4
        val BEFORE: Duration = Duration.ofHours(1)
        val AFTER: Duration = Duration.ofDays(1)
    }
}
