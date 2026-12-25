package com.dewijones92.totum.pins

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable

internal object EveryPin {
    private const val FEED = "https://every.test/feed.xml"

    private val item = MediaItem(
        id = MediaItemId("every-1"),
        sourceId = SourceId(FEED),
        title = "An episode",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://every.test/1.mp3"),
    )

    val byKind: Map<String, Pin> = mapOf(
        "item" to Pin.of(item.asPlayable()),
        "album" to Pin.Album("MPREb_every", "An album", null),
        "playlist" to Pin.Playlist("PLevery", "A playlist", null, music = false),
        "artist" to Pin.Artist("UCevery", "An artist", null, radioPlaylistId = null),
        "radio" to Pin.Radio(null, "RDevery", "A radio", null),
        "discover" to Pin.Discover("UCevery", "An artist", "Discover", null),
        "show" to Pin.Show(FEED, FEED, "A show", null),
        "shuffle-all" to Pin.ShuffleAllOf(
            "every",
            "Shuffle all",
            null,
            listOf(PinnedSource(feed = true, FEED, "A show", FEED, artUrl = null)),
            includeShorts = false,
        ),
        "artist-songs" to Pin.ArtistSongs("VLevery", null, "An artist", null),
    )
}
