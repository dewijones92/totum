package com.dewijones92.totum.data.subscription

import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import kotlinx.coroutines.flow.Flow
import java.time.Instant

/**
 * Persistence port for a pillar's subscriptions. Used by the podcast pillar
 * (RSS feeds have no cloud account, so they persist locally); YouTube channel
 * subscriptions are NOT stored here — they live on the account, read live.
 *
 * [saveSource] replaces the whole feed row, so the [FeedSync] to keep is passed every time; a caller with
 * nothing to say (a backup restore) passes none and the next refresh reads the feed in full.
 */
public interface SubscriptionStore {
    public fun observeSubscriptions(): Flow<List<Subscription>>
    public fun observeItems(): Flow<List<MediaItem>>

    /** Every item dated after [since], in no particular order. One with no date is never among them. */
    public fun observePublishedSince(since: Instant): Flow<List<PublishedItem>>

    /** One source's items, in the order [observeItems] gives them, without reading everybody else's. */
    public suspend fun itemsOf(id: SourceId): List<MediaItem>
    public suspend fun contains(id: SourceId): Boolean
    public suspend fun saveSource(subscription: Subscription, items: List<MediaItem>, sync: FeedSync = FeedSync.NONE)

    public suspend fun saveIfSubscribed(subscription: Subscription, items: List<MediaItem>, sync: FeedSync): Boolean
    public suspend fun removeSource(id: SourceId)
    public suspend fun feedSync(id: SourceId): FeedSync
    public suspend fun knownChapters(id: SourceId): Map<MediaItemId, KnownChapters>
}
