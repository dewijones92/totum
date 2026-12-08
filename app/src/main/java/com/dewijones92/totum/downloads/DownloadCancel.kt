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

enum class CancelScope(val words: String) {
    EVERYTHING("everything running, on the phone and at home"),
    PHONE_ONLY("only what is running on the phone"),
}

class DownloadCancel(
    private val phone: DownloadManager,
    private val home: HomeDownloads?,
    private val scope: CoroutineScope,
) {
    fun cancel(ids: Collection<MediaItemId>, where: String) = cancel(ids, where, reachHome = true)

    fun cancel(id: MediaItemId, where: String) = cancel(listOf(id), where)

    suspend fun cancelEverything(where: String, reach: CancelScope = CancelScope.EVERYTHING) {
        val onPhone = phone.observeDownloads().first().filterValues { it is DownloadState.Downloading }.keys
        val everything = reach == CancelScope.EVERYTHING
        val atHome = if (everything) home?.jobs?.value?.filterValues { it.busy }?.keys.orEmpty() else emptySet()
        Diag.log(
            "download",
            "dewidebug cancel everything asked from $where (scope: ${reach.words}): ${onPhone.size} running on " +
                "the phone, ${atHome.size} running at home",
        )
        cancel(onPhone + atHome, where, reachHome = everything)
    }

    private fun cancel(ids: Collection<MediaItemId>, where: String, reachHome: Boolean) {
        val distinct = ids.distinct()
        if (distinct.isEmpty()) return
        val atHome = if (reachHome) home?.runningAmong(distinct).orEmpty() else emptyList()
        Diag.log(
            "download",
            "dewidebug cancel asked from $where: ${distinct.size} item(s), ${atHome.size} running at home " +
                "(reach: ${if (reachHome) "the phone and home" else "the phone only"}; the phone's own downloads " +
                "among them are stopped too; an item with nothing running is left alone)",
        )
        scope.launch { phone.cancelAll(distinct) }
        if (reachHome) home?.cancelRunning(distinct, where)
    }
}
