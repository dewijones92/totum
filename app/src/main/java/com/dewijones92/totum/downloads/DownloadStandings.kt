package com.dewijones92.totum.downloads

import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

fun DownloadManager.observeStandings(): Flow<Map<MediaItemId, DownloadState>> =
    observeDownloads().distinctUntilChanged { before, now ->
        before.size == now.size && now.all { (id, state) -> before[id]?.let { it::class } == state::class }
    }
