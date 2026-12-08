package com.dewijones92.totum.domain

public val MediaItem.keptOnTheHomeServer: Boolean get() = isTorrent || isJellyfin
