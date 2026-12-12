package com.dewijones92.totum.cli.serve.filing

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption

class ShowTidy(private val library: FolderLibrary) {

    class Move(val from: File, val to: File, val blocker: String?)

    class Left(val file: File, val why: String)

    class Group(
        val title: String,
        val target: String,
        val targetExists: Boolean,
        val folders: List<String>,
        val moves: List<Move>,
        val left: List<Left>,
    )

    class Skipped(val folders: List<String>, val why: String)

    class Plan(val root: File, val groups: List<Group>, val skipped: List<Skipped>)

    class Failure(val move: Move, val why: String)

    class Applied(val done: List<Move>, val failed: List<Failure>)

    private class Verdict(val move: Move?, val left: Left?)

    fun plan(): Plan {
        val root = library.root(Shelf.SERIES).canonicalFile
        val clusters = library.dirs(Shelf.SERIES, "").groupBy { ShowIdentity.title(it) }
            .filterKeys { it.isNotEmpty() }.filterValues { it.size > 1 }
        val groups = mutableListOf<Group>()
        val skipped = mutableListOf<Skipped>()
        clusters.forEach { (title, folders) ->
            val years = folders.mapNotNull { ShowIdentity.year(it) }.distinct()
            if (years.size > 1) {
                val why = "they name different years (${years.joinToString()}), so they may be different shows"
                skipped += Skipped(folders, why)
            } else {
                groups += group(root, title, folders)
            }
        }
        return Plan(root, groups, skipped)
    }

    private fun group(root: File, title: String, folders: List<String>): Group {
        val ordered = folders.sortedByDescending { ShowIdentity.isClean(it) }
        val named = ordered.firstOrNull { ShowIdentity.year(it) != null } ?: ordered.first()
        val target = ordered.first().takeIf { ShowIdentity.isClean(it) } ?: ShowIdentity.folderName(named)
        val planned = mutableSetOf<String>()
        val moves = mutableListOf<Move>()
        val left = mutableListOf<Left>()
        ordered.filter { it != target }.forEach { source ->
            val top = File(root, source)
            files(top).map { verdict(it, top, root, target, planned) }.forEach { verdict ->
                verdict.move?.let { moves += it }
                verdict.left?.let { left += it }
            }
        }
        return Group(title, target, File(root, target).isDirectory, ordered, moves, left)
    }

    private fun verdict(file: File, top: File, root: File, target: String, planned: MutableSet<String>): Verdict {
        val shown = file.relativeTo(top).path.lowercase()
        val season = seasonOf(file, top)
        val why = when {
            file.extension.lowercase() !in MOVABLE -> "not a video or subtitle file"
            FileCheck.EXTRA.any { it in shown } -> "looks like an extra or a sample"
            season == null -> "no season in its name or its folders"
            else -> null
        }
        if (why != null || season == null) return Verdict(null, Left(file, why.orEmpty()))
        val to = File(root, "$target/${seasonDir(target, season)}/${file.name}")
        return when {
            to.exists() -> Verdict(null, Left(file, "${to.relativeTo(root).path} already exists"))
            !planned.add(to.path) -> Verdict(null, Left(file, "another file is already going to ${to.name}"))
            else -> Verdict(Move(file, to, blocker(file, to, root)), null)
        }
    }

    private fun seasonDir(target: String, season: Int): String =
        library.dirs(Shelf.SERIES, target).firstOrNull { Filing.seasonOf(it) == season }
            ?: "Season %02d".format(season)

    private fun files(folder: File): List<File> = Files.walk(folder.toPath()).use { walk ->
        walk.filter { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }.map { it.toFile() }.toList()
            .sortedBy { it.path }
    }

    private fun seasonOf(file: File, top: File): Int? {
        Filing.episodeOf(file.name)?.let { return it.first }
        var dir: File? = file.parentFile
        while (dir != null && dir.path.startsWith(top.path)) {
            Filing.seasonOf(dir.name)?.let { return it }
            dir = dir.parentFile
        }
        return null
    }

    private fun blocker(file: File, to: File, root: File): String? {
        val source = file.parentFile
        val nearest = generateSequence(to.parentFile) { it.parentFile }.first { it.exists() }
        return listOf(source, nearest).firstOrNull { !it.canWrite() }?.let {
            "${it.relativeTo(root).path.ifEmpty { "." }} is owned by ${ownerOf(it)} and is not writable"
        }
    }

    private fun ownerOf(file: File): String =
        runCatching { Files.getOwner(file.toPath()).name }.getOrDefault("someone else")

    fun apply(plan: Plan): Applied {
        val done = mutableListOf<Move>()
        val failed = mutableListOf<Failure>()
        plan.groups.flatMap { it.moves }.forEach { move ->
            val why = move.blocker ?: attempt(move)
            if (why == null) done += move else failed += Failure(move, why)
        }
        return Applied(done, failed)
    }

    private fun attempt(move: Move): String? = try {
        move.to.parentFile.mkdirs()
        Files.move(move.from.toPath(), move.to.toPath())
        null
    } catch (failure: IOException) {
        failure.message ?: failure.javaClass.simpleName
    }

    fun report(plan: Plan, applied: Applied?): String = buildString {
        fun rel(file: File) = file.relativeTo(plan.root).path
        appendLine(if (applied == null) "Show tidy: a DRY RUN, nothing was changed" else "Show tidy: APPLIED")
        appendLine("series library: ${plan.root.path}")
        if (plan.groups.isEmpty() && plan.skipped.isEmpty()) appendLine("No show is split across top-level folders.")
        plan.groups.forEach { group ->
            appendLine()
            appendLine("== ${group.title}: ${group.folders.size} folders for one show ==")
            appendLine("   into: ${group.target}${if (group.targetExists) "" else " (new)"}")
            group.folders.filter { it != group.target }.forEach { appendLine("   from: $it") }
            val blocked = group.moves.count { it.blocker != null }
            appendLine("   ${group.moves.size} file(s) to move ($blocked blocked), ${group.left.size} left in place")
            group.moves.forEach {
                val why = it.blocker?.let { reason -> " [BLOCKED: $reason]" }.orEmpty()
                appendLine("   move: ${rel(it.from)} -> ${rel(it.to)}$why")
            }
            group.left.forEach { appendLine("   left: ${rel(it.file)} (${it.why})") }
        }
        plan.skipped.forEach { appendLine("\nSkipped ${it.folders.joinToString(" | ")}: ${it.why}") }
        if (applied == null) {
            appendLine("\nTo do it, run again with --apply (files are never overwritten and nothing is deleted).")
        } else {
            appendLine("\nMoved ${applied.done.size}, failed ${applied.failed.size}. Nothing was deleted.")
            applied.failed.forEach { appendLine("   failed: ${rel(it.move.from)}: ${it.why}") }
        }
    }

    private companion object {
        val MOVABLE = setOf("mkv", "mp4", "avi", "m4v", "ts", "webm", "mov", "srt", "ass", "ssa", "sub", "idx", "vtt")
    }
}
