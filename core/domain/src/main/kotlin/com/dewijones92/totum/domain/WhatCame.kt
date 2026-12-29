package com.dewijones92.totum.domain

import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.OfferedFormats

/** The way a download's bytes reach this device. */
public enum class DownloadRoute(public val words: String) {
    YT_DLP("yt-dlp"),
    SIGNED_IN("the app's own signed-in route"),
    FROM_THE_STREAM("the bytes of the stream that plays"),
    FROM_HOME("the copy at home"),
}

/** Which file a download really fetches, by which route, and why the routes before it were passed over (ADR 345). */
public data class WhatCame(
    public val route: DownloadRoute,
    public val format: FetchedFormat,
    public val offered: OfferedFormats? = null,
    public val passedOver: List<String> = emptyList(),
)
