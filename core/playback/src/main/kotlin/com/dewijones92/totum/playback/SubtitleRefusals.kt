package com.dewijones92.totum.playback

import com.dewijones92.totum.common.SubtitleTrack

internal object SubtitleRefusals {
    private const val REMEMBERED = 64

    private val refused = LinkedHashSet<String>()

    fun refused(uri: String) = synchronized(refused) {
        refused -= uri
        refused += uri
        if (refused.size > REMEMBERED) refused -= refused.first()
    }

    fun arrived(uri: String) = synchronized(refused) {
        refused -= uri
    }

    fun among(tracks: List<SubtitleTrack>): Set<String> = synchronized(refused) {
        if (refused.isEmpty()) return emptySet()
        tracks.filter { it.playUri in refused }.mapTo(mutableSetOf()) { it.languageCode }
    }
}
