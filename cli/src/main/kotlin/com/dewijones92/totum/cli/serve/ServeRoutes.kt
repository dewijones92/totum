package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.serve.ai.Completer
import com.dewijones92.totum.cli.serve.filing.Jellyfin
import com.dewijones92.totum.cli.serve.jellyfin.JellyfinBrowse
import com.dewijones92.totum.cli.serve.jellyfin.JellyfinNotSetUp
import com.dewijones92.totum.cli.serve.jellyfin.JellyfinProgressSync
import com.dewijones92.totum.cli.serve.jellyfin.JellyfinRoutes
import com.dewijones92.totum.cli.serve.tasks.AiTaskRunner
import com.dewijones92.totum.cli.serve.tasks.OvernightDigests
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineScope
import java.io.File

internal fun CoroutineScope.overnightDigestsFrom(home: HomeDownloads, completer: Completer): OvernightDigests {
    val overnight = OvernightDigests(
        dir = File(home.dataDir, "presummaries"),
        runner = AiTaskRunner(completer),
        transcripts = home.transcriptLoader(),
        captionsOf = home::captionsOf,
    )
    if (System.getenv("TOTUM_PRESUMMARY") == "off") {
        Diag.log("digest", "overnight summaries are switched off by TOTUM_PRESUMMARY=off")
    } else {
        overnight.start(this)
    }
    return overnight
}

internal fun jellyfinRoutesFrom(jellyfin: Jellyfin?): Routes = jellyfin?.let {
    JellyfinRoutes(JellyfinBrowse(it), JellyfinProgressSync(it, System.getenv("TOTUM_JELLYFIN_USER")))
} ?: JellyfinNotSetUp()
