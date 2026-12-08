package com.dewijones92.totum.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import com.dewijones92.totum.R
import com.dewijones92.totum.data.home.HomeJob

internal fun downloadsSummary(
    onPhone: Int,
    inProgress: List<LibraryViewModel.InProgress>,
    failed: List<LibraryViewModel.Failed>,
    home: List<HomeJob>,
): DownloadsSummary {
    val inFlightAtHome = home.filter { it.inFlight }
    val running = activeDownloads(inProgress, inFlightAtHome).size + retryRows(failed, inFlightAtHome).size
    return DownloadsSummary(onPhone, running, failed.count { it.retry == null })
}

data class DownloadsSummary(val onPhone: Int = 0, val running: Int = 0, val failed: Int = 0) {
    @Composable
    fun describe(): String {
        val res = LocalResources.current
        return listOfNotNull(
            res.getQuantityString(R.plurals.downloads_summary_on_phone, onPhone, onPhone),
            running.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.downloads_summary_running, it, it) },
            failed.takeIf { it > 0 }?.let { res.getQuantityString(R.plurals.downloads_summary_failed, it, it) },
        ).joinToString(" · ")
    }
}
