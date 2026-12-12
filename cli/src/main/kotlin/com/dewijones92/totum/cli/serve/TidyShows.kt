package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.Command
import com.dewijones92.totum.cli.serve.filing.FolderLibrary
import com.dewijones92.totum.cli.serve.filing.Jellyfin
import com.dewijones92.totum.cli.serve.filing.MoveJournal
import com.dewijones92.totum.cli.serve.filing.Shelf
import com.dewijones92.totum.cli.serve.filing.ShowTidy
import java.io.File

internal fun tidyShows(
    command: Command.LibraryTidyShows,
    out: (String) -> Unit,
    env: (String) -> String? = System::getenv,
    jellyfin: Jellyfin? = jellyfinFromEnv(env),
): Int {
    val series = env("TOTUM_LIBRARY_SERIES")
    if (series == null) {
        out("TOTUM_LIBRARY_SERIES is not set, so there is no series library to tidy")
        return 1
    }
    val tidy = ShowTidy(FolderLibrary(mapOf(Shelf.SERIES to File(series))))
    val plan = tidy.plan()
    if (!command.apply) {
        out(tidy.report(plan, null))
        return 0
    }
    val applied = tidy.apply(plan)
    val dataDir = File(env("TOTUM_DATA") ?: "${System.getProperty("user.home")}/.totum")
    MoveJournal.inDataDir(dataDir)
        .append(applied.done.map { it.from.canonicalPath to it.to.canonicalPath })
    plan.groups.filter { group -> group.moves.any { it in applied.done } }.forEach { group ->
        jellyfin?.created(Shelf.SERIES, group.target)
    }
    out(tidy.report(plan, applied))
    return if (applied.failed.isEmpty()) 0 else 1
}
