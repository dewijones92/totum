package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.QualityLabel
import java.util.concurrent.ConcurrentHashMap

public class TvVideos(
    private val tvs: CastTvPort,
    /** Nobody is told of these yet. */
    private val waits: (mediaId: String) -> Boolean = { false },
) {
    private val refusals = ConcurrentHashMap<String, String>()
    private val sent = ConcurrentHashMap<String, QualityLabel>()

    public fun sent(mediaId: String, label: QualityLabel?) {
        refusals.remove(mediaId)
        label?.let { sent[mediaId] = it }
        publish()
    }

    public fun refused(mediaId: String, what: String) {
        refusals[mediaId] = what
        sent.remove(mediaId)
        publish()
    }

    public fun forget(mediaId: String) {
        val removed = listOf(refusals.remove(mediaId), sent.remove(mediaId))
        if (removed.any { it != null }) publish()
    }

    public fun clear() {
        refusals.clear()
        sent.clear()
        publish()
    }

    public fun publish(): Unit =
        tvs.videos(refusals.filterKeys { !waits(it) }, sent.filterKeys { !waits(it) })
}
