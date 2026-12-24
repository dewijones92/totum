package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.titleOf
import kotlinx.coroutines.flow.first
import java.io.File

internal class HomeMoves(
    private val moving: KeptAtHome,
    private val notices: HomeNotices,
    private val downloads: DownloadManager,
    private val deleteOnPhone: (MediaItemId) -> Unit,
) {

    private val seen = mutableSetOf<String>()
    private val begunNow = mutableSetOf<String>()
    private val waitingForThePicture = mutableSetOf<String>()

    fun begin(id: MediaItemId) {
        waitingForThePicture -= id.value
        moving.keep(id.value)
        begunNow += id.value
    }

    fun copyOnly(id: MediaItemId) {
        if (id.value !in moving.ids.value) return
        moving.release(id.value)
        Diag.log(TAG, "${id.value}: asked to copy home, so the earlier move is dropped and the phone copy stays")
    }

    fun refused(item: MediaItem) {
        if (item.id.value !in moving.ids.value) return
        moving.release(item.id.value)
        Diag.warn(TAG, "\"${item.title}\": not moved, the phone copy stays")
    }

    suspend fun finish(now: Map<MediaItemId, HomeJob>, onPhone: Map<MediaItemId, DownloadState>) {
        moving.ids.value.forEach { raw ->
            val id = MediaItemId(raw)
            settle(raw, now[id], onPhone[id])
        }
    }

    private suspend fun settle(raw: String, job: HomeJob?, local: DownloadState?) {
        if (job != null) seen += raw
        when (job?.state) {
            HomeJobState.DONE -> {
                val phoneHasThePicture = local is DownloadState.Downloaded && !local.audioOnly
                if (job.audioOnly && phoneHasThePicture) return waitForThePicture(raw, job)
                moving.release(raw)
                Diag.log(TAG, "\"${job.item.title}\": home has it; deleting the phone's copy, as asked")
                deleteOnPhone(MediaItemId(raw))
            }
            HomeJobState.FAILED -> {
                moving.release(raw)
                Diag.warn(TAG, "$raw: the move home failed; the phone copy stays")
            }
            null -> dropIfGone(raw)
            else -> Unit
        }
    }

    private fun waitForThePicture(raw: String, job: HomeJob) {
        if (raw in begunNow) {
            if (waitingForThePicture.add(raw)) {
                Diag.log(TAG, "$raw: home's copy is sound only; the phone's full copy stays until home has one")
            }
            return
        }
        moving.release(raw)
        Diag.warn(
            TAG,
            "$raw: move dropped, it was left from an earlier run, so nothing is sending the picture, and home has " +
                "only the sound; the phone copy stays",
        )
        sayTheAppClosed(ItemShields.titleOf(job.item), keeps = "video")
    }

    private suspend fun dropIfGone(raw: String) {
        val leftOver = raw !in seen
        if (leftOver && raw in begunNow) return
        moving.release(raw)
        val why = if (leftOver) "it was left from an earlier run" else "its job went from home"
        Diag.warn(TAG, "$raw: move dropped, $why; the phone copy stays")
        if (leftOver) sayItWasNeverSent(raw)
    }

    /** Only a file still on the phone was being sent. Without one the Pi was asked to fetch it, and still may. */
    private suspend fun sayItWasNeverSent(raw: String) {
        val copy = downloads.observeDownloaded().first().firstOrNull { it.item.id.value == raw }
        if (copy == null || !File(copy.localPath).isFile) {
            Diag.log(TAG, "$raw: no file of it on the phone, so nothing is said about the dropped move")
            return
        }
        sayTheAppClosed(ItemShields.titleOf(copy.item), keeps = if (copy.audioOnly) "sound" else "video")
    }

    private fun sayTheAppClosed(title: String, keeps: String) =
        notices.refused(title, "sending stopped when the app closed; the phone keeps its $keeps")
}
