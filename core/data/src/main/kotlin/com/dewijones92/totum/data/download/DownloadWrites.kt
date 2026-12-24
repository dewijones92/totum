package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.delay
import java.io.IOException

internal class DownloadWrites(private val store: DownloadStore, private val item: PlayableItem) {

    private val name = "\"${item.item.title}\""
    private var skipped = 0

    suspend fun record(reported: DownloadState, recorded: DownloadState, audioOnly: Boolean) {
        if (reported is DownloadState.Downloading) {
            progress(recorded, audioOnly)
            return
        }
        untilWritten("how $name ended") { store.put(item, recorded, audioOnly) }
        if (skipped > 0) {
            Diag.log("download", "dewidebug $name: $skipped progress write(s) failed and were skipped along the way")
        }
    }

    private suspend fun progress(recorded: DownloadState, audioOnly: Boolean) {
        try {
            store.put(item, recorded, audioOnly)
        } catch (failure: IOException) {
            skipped++
            Vitals.add("download.progressWritesSkipped")
            if (skipped == 1) {
                Diag.warn(
                    "download",
                    "dewidebug $name: its progress could not be written, so that write is skipped and the " +
                        "download carries on; further ones are counted",
                    failure,
                )
            }
        }
    }
}

internal suspend fun <T> untilWritten(what: String, write: suspend () -> T): T {
    var failures = 0
    while (true) {
        try {
            val written = write()
            if (failures > 0) Diag.log("download", "dewidebug $what was written after $failures failed write(s)")
            return written
        } catch (failure: IOException) {
            val waitMs = WRITE_WAITS_MS.getOrElse(failures) { WRITE_WAITS_MS.last() }
            failures++
            Vitals.add("download.finalWritesRetried")
            Diag.warn(
                "download",
                "dewidebug $what could not be written (failure $failures); trying again in ${waitMs}ms",
                failure,
            )
            delay(waitMs)
        }
    }
}

internal val WRITE_WAITS_MS = listOf(1_000L, 5_000L, 15_000L, 60_000L)
