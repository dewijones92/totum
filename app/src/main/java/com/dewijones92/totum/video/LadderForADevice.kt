package com.dewijones92.totum.video

import com.dewijones92.totum.playback.VideoRung

/** What a device may choose from: up to [atMost], or the lowest there is when all of them are higher (ADR 362). */
internal fun VideoResolver.Resolved.ladderForADevice(atMost: Int?): List<VideoRung> {
    val all = qualities.flatMap { it.frameRateRungs + it.alternates }.filter { it.audioUrl != null }
        .map { VideoRung(it.videoUrl, it.height, it.codec, it.fps) }
    if (atMost == null) return all
    val lowest = all.minOfOrNull { it.height }
    return all.filter { it.height <= atMost }.ifEmpty { all.filter { it.height == lowest } }
}
