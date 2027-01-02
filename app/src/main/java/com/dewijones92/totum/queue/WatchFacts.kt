package com.dewijones92.totum.queue

import com.dewijones92.totum.common.youTubeChannelUrl
import com.dewijones92.totum.common.youTubeThumbnailUrl
import com.dewijones92.totum.common.youTubeVideoId
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PublishedAge
import com.dewijones92.totum.domain.titleIsKnown
import com.dewijones92.totum.innertube.related.RelatedResult
import com.dewijones92.totum.innertube.related.YouTubeRelated
import java.time.Instant

/** What a watch page says about its video. */
internal class WatchFacts(
    val publishedAt: Instant?,
    val viewsText: String?,
    val description: String? = null,
    val title: String? = null,
    val author: String? = null,
    val channelId: String? = null,
) {
    val sayNothing: Boolean
        get() = publishedAt == null && viewsText == null && description.isNullOrBlank() &&
            title.isNullOrBlank() && author.isNullOrBlank()
}

/** Null: no answer, or one with nothing of the video in it. Every video has a date, so it is gone or not understood. */
internal suspend fun YouTubeRelated.watchFactsOf(id: MediaItemId): WatchFacts? =
    (relatedTo(id.value) as? RelatedResult.Success)?.let {
        val published = PublishedAge.best(it.publishedOn, it.publishedAgo, Instant.now())
        WatchFacts(published, it.viewsText, it.description, it.title, it.author, it.channelId)
    }?.takeUnless { it.sayNothing }

/** The title, author, date, views and thumbnail, where the row lacks them. */
internal fun MediaItem.learning(facts: WatchFacts): MediaItem {
    val titled = if (!titleIsKnown && !facts.title.isNullOrBlank()) copy(title = facts.title) else this
    val authored = if (titled.author == null && !facts.author.isNullOrBlank()) {
        titled.copy(author = facts.author)
    } else {
        titled
    }
    val sourced = if (authored.sourceUrl == null && facts.channelId != null) {
        authored.copy(sourceUrl = youTubeChannelUrl(facts.channelId))
    } else {
        authored
    }
    val pictured = if (sourced.thumbnailUrl == null) {
        sourced.mediaUrl?.youTubeVideoId()?.let(::youTubeThumbnailUrl)?.let { sourced.copy(thumbnailUrl = it) }
            ?: sourced
    } else {
        sourced
    }
    val dated = if (pictured.saysNoDate && facts.publishedAt != null) {
        pictured.copy(publishedAt = facts.publishedAt)
    } else {
        pictured
    }
    return if (dated.viewsText == null && facts.viewsText != null) dated.copy(viewsText = facts.viewsText) else dated
}
