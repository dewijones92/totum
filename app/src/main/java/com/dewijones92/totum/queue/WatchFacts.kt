package com.dewijones92.totum.queue

import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PublishedAge
import com.dewijones92.totum.innertube.related.RelatedResult
import com.dewijones92.totum.innertube.related.YouTubeRelated
import java.time.Instant

/** What a watch page says about its video. */
internal class WatchFacts(val publishedAt: Instant?, val viewsText: String?, val description: String? = null) {
    val sayNothing: Boolean get() = publishedAt == null && viewsText == null && description.isNullOrBlank()
}

/** Null: no answer, or one with nothing of the video in it. Every video has a date, so it is gone or not understood. */
internal suspend fun YouTubeRelated.watchFactsOf(id: MediaItemId): WatchFacts? =
    (relatedTo(id.value) as? RelatedResult.Success)?.let {
        val published = PublishedAge.best(it.publishedOn, it.publishedAgo, Instant.now())
        WatchFacts(published, it.viewsText, it.description)
    }?.takeUnless { it.sayNothing }

/** The date and the views, where the row lacks them. */
internal fun MediaItem.learning(facts: WatchFacts): MediaItem {
    val dated = if (saysNoDate && facts.publishedAt != null) copy(publishedAt = facts.publishedAt) else this
    return if (dated.viewsText == null && facts.viewsText != null) dated.copy(viewsText = facts.viewsText) else dated
}
