package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.StreamTee

public fun phoneDownloadRoutes(
    atHome: (PlayableItem) -> HomeCopy?,
    http: DownloadStrategy,
    tee: StreamTee,
    onItsOwn: DownloadStrategy,
    tellLarger: (LargerThanAsked) -> Unit = {},
    deviceBestHeight: () -> Int? = { null },
): DownloadStrategy = HomeCopyFirst(
    atHome,
    http,
    next = TeeDownloadStrategy(fallback = onItsOwn, tee = tee),
    tellLarger = tellLarger,
    deviceBestHeight = deviceBestHeight,
)
