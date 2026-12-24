package com.dewijones92.totum.data.importexport

import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.Subscription
import com.dewijones92.totum.domain.youTubeChannelId
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The subscription list as JSON: every podcast feed and every YouTube channel the
 * user is subscribed to, in one machine-readable document.
 *
 * The OPML export ([OpmlExporter]) is for other podcast apps; this is for tools
 * that want to *query* the list — an assistant asking "what am I subscribed to?" —
 * so each entry says what it is (a podcast or a channel) and carries the stable
 * identity of the source (feed URL, YouTube channel id) rather than a display
 * string. Versioned like [com.dewijones92.totum.data.backup.Backup]: bump
 * [SubscriptionsJson.CURRENT_VERSION] only when an older reader could not read a
 * newer file correctly.
 */
@Serializable
public data class SubscriptionsJson(
    val version: Int = CURRENT_VERSION,
    val subscriptions: List<SubscriptionJson> = emptyList(),
) {
    public companion object {
        public const val CURRENT_VERSION: Int = 1
    }
}

@Serializable
public data class SubscriptionJson(
    /** [TYPE_PODCAST] or [TYPE_YOUTUBE_CHANNEL]. */
    val type: String,
    val title: String,
    /** Podcasts: the RSS feed URL — the feed's identity, and how it is re-subscribed. */
    val feedUrl: String? = null,
    val websiteUrl: String? = null,
    /** Podcasts: when the subscription was made. Channels live on the YouTube account, which does not tell us. */
    val subscribedAtEpochMs: Long? = null,
    /** Channels: the stable `UC…` id, when the channel URL carries one. */
    val channelId: String? = null,
    val channelUrl: String? = null,
) {
    public companion object {
        public const val TYPE_PODCAST: String = "podcast"
        public const val TYPE_YOUTUBE_CHANNEL: String = "youtube_channel"
    }
}

public class SubscriptionsJsonExporter {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
    }

    public fun export(podcasts: List<Subscription>, channels: List<MediaSource.VideoChannel>): String {
        val entries = podcasts.map(::entryFor) + channels.map(::entryFor)
        return json.encodeToString(
            SubscriptionsJson.serializer(),
            SubscriptionsJson(subscriptions = entries.sortedWith(compareBy({ it.type }, { it.title.lowercase() }))),
        )
    }

    private fun entryFor(subscription: Subscription): SubscriptionJson {
        val feed = subscription.source as? MediaSource.PodcastFeed
        return SubscriptionJson(
            type = SubscriptionJson.TYPE_PODCAST,
            title = subscription.source.title,
            feedUrl = feed?.feedUrl?.value,
            websiteUrl = feed?.websiteUrl?.value,
            subscribedAtEpochMs = subscription.subscribedAt.toEpochMilli(),
        )
    }

    private fun entryFor(channel: MediaSource.VideoChannel): SubscriptionJson = SubscriptionJson(
        type = SubscriptionJson.TYPE_YOUTUBE_CHANNEL,
        title = channel.title,
        channelId = channel.youTubeChannelId,
        channelUrl = channel.channelUrl.value,
    )
}
