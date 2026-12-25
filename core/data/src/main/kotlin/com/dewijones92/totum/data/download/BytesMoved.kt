package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState

internal class BytesMoved(private val firstMoved: (from: Long, to: Long) -> Unit) {
    private var furthest: Long? = null
    private var wholeFiles = 0L
    private var lastWhole: Long? = null

    var inAll: Long = 0L
        private set

    val reached: Long get() = wholeFiles + (furthest ?: 0L)

    fun seen(state: DownloadState.Downloading) {
        val place = state.downloadedBytes
        if (place == 0L && state.totalBytes == null) return
        val before = furthest ?: place
        if (place == state.totalBytes) fileIsWhole(place) else furthest = maxOf(before, place)
        if (place <= before) return
        if (inAll == 0L) firstMoved(before, place)
        inAll += place - before
    }

    private fun fileIsWhole(size: Long) {
        val toldBefore = furthest == null && size == lastWhole
        if (!toldBefore) wholeFiles += size
        furthest = null
        lastWhole = size
    }
}
