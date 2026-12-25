package com.dewijones92.totum.domain

public val MediaItem.keptOnTheHomeServer: Boolean get() = isTorrent || isJellyfin

public val PlayableItem.comesInOneSize: Boolean get() = item.keptOnTheHomeServer || handle is PlayHandle.Podcast
