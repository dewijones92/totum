package com.dewijones92.totum.cli.serve.filing

import com.dewijones92.totum.common.Diag
import java.io.File

internal class Placed(val dir: File, val fileName: String, val fallback: String?)

internal class FolderPlacer(private val library: FolderLibrary) {

    private class Candidate(val top: String, val kind: String)

    fun place(plan: FilePlan, wanted: File, name: String, from: String?): Placed? {
        val shelf = Shelf.entries.first { it.folder == plan.shelf }
        val root = library.root(shelf).canonicalFile
        val shown = wanted.relativeTo(root).path
        wanted.mkdirs()
        val writable = wanted.isDirectory && wanted.canWrite()
        Diag.log(
            "filing",
            "dewidebug folder for \"$name\": wanted=$shown exists=${wanted.isDirectory} writable=$writable",
        )
        if (writable) return Placed(wanted, plan.fileName, null)
        val placed = if (plan.action == FilePlan.Action.EPISODE) {
            episodeElsewhere(root, plan, name, from)
        } else {
            filmElsewhere(root, name, from)
        }
        if (placed == null) {
            Diag.warn("filing", "\"$name\": wanted=$shown writable=false and no other folder could be made")
            return null
        }
        val chosen = placed.dir.relativeTo(root).path
        val note = "$shown is not writable (owner or permissions), so it went into $chosen (${placed.fallback})"
        Diag.log("filing", "\"$name\": wanted=$shown writable=false chosen=$chosen reason=${placed.fallback}")
        return Placed(placed.dir, placed.fileName, note)
    }

    private fun episodeElsewhere(root: File, plan: FilePlan, name: String, from: String?): Placed? {
        val subject = ShowIdentity.subjectOf(name, from)
        val wantedTop = plan.folder.substringBefore('/')
        val below = plan.folder.split('/').drop(1)
        val clean = ShowIdentity.folderName(subject)
        if (clean.isEmpty()) return null
        val same = ShowIdentity.foldersFor(subject, library.dirs(Shelf.SERIES, "")).filter { it != wantedTop }
        val candidates = same.map { Candidate(it, "an existing folder for the same show") } +
            listOfNotNull(
                Candidate(clean, "the clean folder for the show").takeIf { clean != wantedTop && clean !in same },
            ) +
            (1..FRESH_TRIES).map {
                Candidate(
                    ShowIdentity.splitName(clean, it),
                    "a tagged copy of the clean name, because the clean name is taken and not writable",
                )
            }
        return candidates.firstNotNullOfOrNull { candidate ->
            val season = seasonBelow(candidate.top, below, name)
            usable(root, File(root, listOf(candidate.top, season).filter { it.isNotEmpty() }.joinToString("/")))
                ?.let { Placed(it, plan.fileName, candidate.kind) }
        }
    }

    private fun filmElsewhere(root: File, name: String, from: String?): Placed? {
        val clean = Filing.byRules(name, library, from)
        val folders = (1..FRESH_TRIES).map { if (it == 1) clean.folder else numbered(clean.folder, it) }
        return folders.firstNotNullOfOrNull { folder ->
            usable(root, File(root, folder))?.let {
                Placed(it, clean.fileName, "the clean folder for the film, or a numbered copy of it")
            }
        }
    }

    private fun seasonBelow(top: String, below: List<String>, name: String): String {
        if (below.isEmpty()) return ""
        val season = Filing.seasonOf(below.last()) ?: Filing.episodeOf(name)?.first
        val held = library.dirs(Shelf.SERIES, top)
        return held.firstOrNull { season != null && Filing.seasonOf(it) == season } ?: below.joinToString("/")
    }

    private fun usable(root: File, folder: File): File? {
        val candidate = folder.canonicalFile
        val inside = candidate.path.startsWith(root.path + File.separator)
        return candidate.takeIf { inside && (it.mkdirs() || it.isDirectory) && it.canWrite() }
    }

    private fun numbered(folder: String, n: Int): String {
        val top = folder.substringBefore('/')
        return "$top ($n)" + folder.substringAfter(top, "")
    }

    private companion object {
        const val FRESH_TRIES = 6
    }
}
