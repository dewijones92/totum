package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.ytdlp.MediaMetadata

/**
 * Recently resolved videos, least-recently-resolved first, [most] at most, reused until they go stale.
 *
 * Extraction measured 7.2 SECONDS on a real device, and because videos resolve just-in-time that was
 * seven seconds of silence between every track. Prefetching only helps if the answer survives to be
 * used, hence this.
 *
 * It held exactly ONE, which was enough when it only handed a prefetched result to the next play.
 * Tapping through a few videos then evicted each on the next, so going back to one just played
 * re-extracted it: a real report (0.1.227) shows the same video extracted three times in under a
 * minute at 20-26s each. How long a URL is trusted is what keeps it from going stale, not the count,
 * so holding a handful is no less safe than holding one.
 *
 * Every use takes the lock. One [VideoResolver] serves every device, download and request on the Pi,
 * so two videos finish at once on two threads, and making room for one walks what the other is adding.
 */
internal class RecentlyResolved(private val most: Int = MOST) {

    data class Entry(
        val resolved: VideoResolver.Resolved,
        val at: Long,
        /** Kept so switching audio track re-picks streams without paying for another extraction. */
        val metadata: MediaMetadata? = null,
        val sourceId: SourceId? = null,
        val screen: String = "phone",
    )

    private val held = LinkedHashMap<HttpUrl, Entry>()

    @Synchronized
    fun of(watchUrl: HttpUrl): Entry? = held[watchUrl]

    /** An [entry] that came without its metadata keeps what was held for the same video. */
    @Synchronized
    fun keep(watchUrl: HttpUrl, entry: Entry) {
        // Re-inserting makes a re-resolved video the newest, so LinkedHashMap's insertion
        // order is a least-recently-resolved order and the first key is the one to drop.
        val before = held.remove(watchUrl)
        held[watchUrl] = if (entry.metadata == null) entry.copy(metadata = before?.metadata) else entry
        while (held.size > most) held.remove(held.keys.first())
    }

    /** Whether it was held at all. */
    @Synchronized
    fun forget(watchUrl: HttpUrl): Boolean = held.remove(watchUrl) != null

    private companion object {
        /**
         * Enough to cover flicking between a few videos without holding URLs so long that
         * the TTL stops being the thing that governs staleness.
         */
        const val MOST = 8
    }
}
