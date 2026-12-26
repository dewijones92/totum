package com.dewijones92.totum.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TimelineWithUpdatedMediaItem
import androidx.media3.exoplayer.source.WrappingMediaSource

@UnstableApi
internal class NamedAsPlayed(held: MediaSource, @Volatile private var playing: MediaItem) : WrappingMediaSource(held) {

    override fun updateMediaItem(mediaItem: MediaItem) {
        playing = mediaItem
        super.updateMediaItem(mediaItem)
    }

    override fun onChildSourceInfoRefreshed(newTimeline: Timeline) {
        refreshSourceInfo(TimelineWithUpdatedMediaItem.create(newTimeline, playing))
    }
}
