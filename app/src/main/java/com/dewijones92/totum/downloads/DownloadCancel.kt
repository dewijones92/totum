package com.dewijones92.totum.downloads

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.home.busy
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.downloads.home.HomeDownloads
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class DownloadCancel(
    private val phone: DownloadManager,
    private val home: HomeDownloads,
    private val scope: CoroutineScope,
) {
    fun cancel(ids: Collection<MediaItemId>, where: String) {
        val distinct = ids.distinct()
        if (distinct.isEmpty()) return
        val atHome = home.runningAmong(distinct)
        Diag.log(
            "download",
            "dewidebug cancel asked from $where: ${distinct.size} item(s), ${atHome.size} running at home " +
                "(the phone's own downloads among them are stopped too; an item with nothing running is left alone)",
        )
        scope.launch { distinct.forEach { phone.cancel(it) } }
        home.cancelRunning(distinct, where)
    }

    fun cancel(id: MediaItemId, where: String) = cancel(listOf(id), where)

    suspend fun cancelEverything(where: String) {
        val onPhone = phone.observeDownloads().first().filterValues { it is DownloadState.Downloading }.keys
        val atHome = home.jobs.value.filterValues { it.busy }.keys
        Diag.log(
            "download",
            "dewidebug cancel everything asked from $where: ${onPhone.size} running on the phone, " +
                "${atHome.size} running at home",
        )
        cancel(onPhone + atHome, where)
    }
}
