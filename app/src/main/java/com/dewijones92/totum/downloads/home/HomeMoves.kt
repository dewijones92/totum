package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.ItemShields
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId

internal class HomeMoves(
    private val moving: KeptAtHome,
    private val notices: HomeNotices,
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

    fun finish(now: Map<MediaItemId, HomeJob>, onPhone: Map<MediaItemId, DownloadState>) {
        moving.ids.value.forEach { raw ->
            val id = MediaItemId(raw)
            settle(raw, now[id], onPhone[id])
        }
    }

    private fun settle(raw: String, job: HomeJob?, local: DownloadState?) {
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
        notices.refused(ItemShields.titleOf(job.item), "sending stopped when the app closed; the phone keeps its video")
    }

    private fun dropIfGone(raw: String) {
        if (raw !in seen && raw in begunNow) return
        moving.release(raw)
        val why = if (raw in seen) "its job went from home" else "it was left from an earlier run"
        Diag.warn(TAG, "$raw: move dropped, $why; the phone copy stays")
    }
}
