package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.BuildInfo
import com.dewijones92.totum.cli.serve.filing.Jellyfin
import com.dewijones92.totum.data.torrent.Cinemeta
import com.dewijones92.totum.playback.cast.MediaTools
import com.dewijones92.totum.polite.Politeness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File

/** What the home server fetches and keeps: where it goes, who files it, and how the parts it needs are doing. */
internal fun CoroutineScope.homeDownloadsFromEnv(
    dataDir: File,
    brain: Brain,
    jellyfin: Jellyfin?,
    polite: Politeness,
    mediaTools: MediaTools,
): HomeDownloads {
    val downloadDir = File(System.getenv("TOTUM_DOWNLOADS") ?: "${System.getProperty("user.home")}/totum-downloads")
    val health = HomeHealth(
        HomeHealth.Probes(
            freeBytes = { downloadDir.apply { mkdirs() }.usableSpace },
            ai = aiStateProbe(),
            jellyfin = jellyfin?.let { j -> { withContext(Dispatchers.IO) { j.reachable() } } },
            youTube = polite,
            wentBack = PiWentBack(File(dataDir, PiWentBack.NOTE), BuildInfo.VERSION)::current,
        ),
    )
    return HomeDownloads(
        dataDir = dataDir,
        downloadDir = downloadDir,
        scope = this,
        rewrites = rewritesFrom(System.getenv("TOTUM_REWRITE")),
        filer = filerFromEnv(brain, jellyfin, problems = health.filing),
        health = health,
        polite = polite,
        posterFor = Cinemeta(OkHttpClient())::posterFor,
        mediaTools = mediaTools,
    )
}
