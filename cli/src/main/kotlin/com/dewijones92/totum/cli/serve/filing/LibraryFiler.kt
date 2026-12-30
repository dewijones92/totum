package com.dewijones92.totum.cli.serve.filing

import com.dewijones92.totum.cli.serve.FilingProblems
import com.dewijones92.totum.common.Diag
import java.io.File
import java.io.IOException
import java.nio.file.Files

class LibraryFiler(
    private val library: FolderLibrary,
    private val jellyfin: Jellyfin?,
    private val decide: suspend (FileRequest) -> FilePlan,
    private val refused: suspend (String) -> Unit = {},
    private val sidecars: ((File) -> List<File>)? = null,
    private val remux: ((File) -> MkvRemuxOutcome)? = null,
    private val problems: FilingProblems? = null,
) {
    sealed interface Outcome {
        data class Moved(val file: File, val plan: FilePlan, val note: String) : Outcome
        data class Left(val why: String) : Outcome
    }

    interface Following {
        fun starting(from: File, to: File)

        suspend fun landed(from: File, moved: Outcome.Moved)

        object Nobody : Following {
            override fun starting(from: File, to: File) = Unit
            override suspend fun landed(from: File, moved: Outcome.Moved) = Unit
        }
    }

    private val placer = FolderPlacer(library)

    fun lost(): LostFilings = LostFilings(library)

    fun lookup(): LibraryLookup? = jellyfin?.let { LibraryLookup(it, library) }

    suspend fun file(
        source: File,
        name: String,
        from: String?,
        following: Following = Following.Nobody,
    ): Outcome {
        val unfit = when {
            name.substringAfterLast('.', "").lowercase() !in FileCheck.VIDEO -> "not a video file"
            !source.isFile -> "the downloaded file is missing"
            else -> null
        }
        if (unfit != null) return left(name, unfit)
        remux?.invoke(source)?.let { outcome ->
            if (outcome is MkvRemuxOutcome.Failed) {
                problems?.add(
                    "$name (remux)",
                    "⚠️ \"$name\" has its Tracks after its first cluster and could not be fixed: ${outcome.why}",
                )
            }
        }
        val plan = planFor(FileRequest(name, source.length(), Filing.context(name, library, from), from))
        if (plan.action == FilePlan.Action.LEAVE) return left(name, "the brain said leave it: ${plan.reason}")
        return move(source, name, plan, from, following)
    }

    private suspend fun move(
        source: File,
        name: String,
        plan: FilePlan,
        from: String?,
        following: Following,
    ): Outcome {
        val shelf = Shelf.entries.first { it.folder == plan.shelf }
        val root = library.root(shelf).canonicalFile
        val wanted = File(root, plan.folder).canonicalFile
        if (!wanted.path.startsWith(root.path + File.separator)) {
            return left(name, "\"${plan.folder}\" is outside ${root.path}")
        }
        val placed = placer.place(plan, wanted, name, from)
        if (placed == null) {
            val shown = wanted.relativeTo(root).path
            problems?.add(name, "⚠️ \"$name\" could not be filed: $shown is not writable (owner or permissions)")
            return left(
                name,
                "can't write to ${wanted.path} (owner or permissions), and no clean folder could be made beside it",
            )
        }
        val target = unused(File(placed.dir, placed.fileName))
        val moved = runCatching {
            following.starting(source, target)
            Files.move(source.toPath(), target.toPath()).toFile()
        }.getOrElse { return left(name, "the move to ${target.path} failed: ${it.message}") }
        problems?.clear(name)
        val outcome = Outcome.Moved(moved, plan, filingNote(plan, placed.fallback))
        Diag.log("filing", "filed \"$name\" -> ${moved.path} (${outcome.note})")
        following.landed(source, outcome)
        if (!moved.isFile) return outcome
        placed.fallback?.let { warnTwice(name, plan, moved.relativeTo(root).path, it) }
        makeSidecars(moved)
        jellyfin?.created(shelf, moved.relativeTo(root).path)
        return outcome
    }

    private fun makeSidecars(moved: File) {
        try {
            sidecars?.invoke(moved)
        } catch (failed: IOException) {
            Diag.warn("filing", "dewidebug no subtitle files made beside ${moved.name}; it stays filed", failed)
        }
    }

    private fun filingNote(plan: FilePlan, fallback: String?): String =
        "${plan.action} ${plan.shelf}/${plan.folder}: ${plan.reason}" + (fallback?.let { "; fallback: $it" } ?: "")

    private fun warnTwice(name: String, plan: FilePlan, filedAs: String, fallback: String) {
        val twice = if (plan.action == FilePlan.Action.EPISODE) {
            "this show may appear twice in Jellyfin until its folders are merged (totum library tidy-shows)"
        } else {
            "this film may be listed twice in Jellyfin until its folders are tidied"
        }
        problems?.add("$name (filed elsewhere)", "⚠️ \"$name\" was filed into $filedAs: $fallback; $twice")
    }

    private suspend fun planFor(request: FileRequest): FilePlan {
        val asked = runCatching { decide(request) }
            .onFailure { Diag.warn("filing", "the brain could not file \"${request.name}\"; filing by rules", it) }
            .getOrNull()
        val refused = asked?.let { PlanCheck.problem(it, request.name) }
        if (refused != null) {
            Diag.warn("filing", "the brain's plan for \"${request.name}\" was refused ($refused); filing by rules")
            this.refused("plan for \"${request.name}\" refused: $refused")
        }
        val accepted = asked?.takeIf { refused == null }?.let { PlanCheck.snapped(it, library) }
        if (accepted != null) {
            if (accepted.folder != asked?.folder) {
                Diag.log(
                    "filing",
                    "dewidebug \"${request.name}\": the brain's folder \"${asked?.folder}\" was snapped to " +
                        "\"${accepted.folder}\", the folder this show already has",
                )
            }
            return accepted
        }
        if (request.from.orEmpty().startsWith(YOUTUBE_FROM)) {
            Diag.log(
                "filing",
                "\"${request.name}\" is from YouTube and has no accepted plan: left, never filed by rules"
            )
            return FilePlan(FilePlan.Action.LEAVE, "", "", request.name, "no plan from the brain for a YouTube video")
        }
        return Filing.byRules(request.name, library, request.from)
    }

    private fun left(name: String, why: String): Outcome {
        Diag.log("filing", "left \"$name\" where it is: $why")
        return Outcome.Left(why)
    }

    private fun unused(wanted: File): File {
        if (!wanted.exists()) return wanted
        val base = wanted.nameWithoutExtension
        val ext = wanted.extension
        return generateSequence(2) { it + 1 }.map { File(wanted.parentFile, "$base ($it).$ext") }.first { !it.exists() }
    }
}

internal const val YOUTUBE_FROM = "YouTube channel:"
