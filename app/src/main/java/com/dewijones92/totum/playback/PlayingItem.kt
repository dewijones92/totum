package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

fun Flow<PlaybackState?>.playingItem(): Flow<MediaItemId?> =
    map { state -> state?.takeIf { it.isPlaying }?.itemId }.distinctUntilChanged()
