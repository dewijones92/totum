package com.dewijones92.totum.data.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId

internal val lgTv = Target("lg-tv", "LG TV", TargetKind.TV)

internal val soundbar = Target("bar", "Soundbar", TargetKind.SPEAKER)

internal fun playableFilm(id: String) = PlayableItem(
    MediaItem(MediaItemId(id), SourceId("c"), "Film $id", publishedAt = null, duration = null),
    PlayHandle.Podcast(audioUrl = HttpUrl.of("https://example.com/$id.mp3")),
)

internal fun stateOn(target: Target, item: String?, playing: Boolean, starting: Boolean = false) = TargetState(
    target,
    entries = listOfNotNull(item?.let { TargetEntry(playableFilm(it).toBackup()) }),
    at = if (item == null) -1 else 0,
    playing = playing,
    starting = starting,
)

internal fun began(target: Target, item: String) = TargetPlayBegan(target, playableFilm(item))
