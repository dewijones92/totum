package com.dewijones92.totum.domain

public object TorrentIds {
    public const val PREFIX: String = "torrent:"
    public val SOURCE: SourceId = SourceId("torrent")

    public fun hashOf(id: String): String? {
        if (!id.startsWith(PREFIX)) return null
        return id.removePrefix(PREFIX).substringBefore(':').lowercase().ifEmpty { null }
    }
}

public val MediaItemId.isTorrent: Boolean get() = value.startsWith(TorrentIds.PREFIX)

public val MediaItem.isTorrent: Boolean get() = sourceId == TorrentIds.SOURCE || id.isTorrent
