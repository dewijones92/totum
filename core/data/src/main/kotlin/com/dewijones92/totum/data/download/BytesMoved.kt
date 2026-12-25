package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState

internal class BytesMoved(private val firstMoved: (from: Long, to: Long) -> Unit) {
    private var furthest: Long? = null

    var inAll: Long = 0L
        private set

    fun seen(state: DownloadState.Downloading) {
        val place = state.downloadedBytes
        if (place == 0L && state.totalBytes == null) return
        val before = furthest ?: place
        furthest = if (place == state.totalBytes) null else maxOf(before, place)
        if (place <= before) return
        if (inAll == 0L) firstMoved(before, place)
        inAll += place - before
    }
}
