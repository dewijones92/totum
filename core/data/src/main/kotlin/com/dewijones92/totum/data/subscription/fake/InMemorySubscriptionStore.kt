package com.dewijones92.totum.data.subscription.fake

import com.dewijones92.totum.data.subscription.FeedSync
import com.dewijones92.totum.data.subscription.KnownChapters
import com.dewijones92.totum.data.subscription.PublishedItem
import com.dewijones92.totum.data.subscription.SubscriptionStore
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import java.time.Instant

/** What the real store's query answers, for every fake that holds whole items. */
public fun List<MediaItem>.publishedSince(since: Instant): List<PublishedItem> = mapNotNull { item ->
    item.publishedAt?.takeIf { it.isAfter(since) }?.let { PublishedItem(item.id, it) }
}

/** In-memory [SubscriptionStore] for tests and previews. */
public class InMemorySubscriptionStore : SubscriptionStore {

    private class Saved(val subscription: Subscription, val items: List<MediaItem>, val sync: FeedSync)

    private val sources = MutableStateFlow<Map<SourceId, Saved>>(emptyMap())

    override fun observeSubscriptions(): Flow<List<Subscription>> =
        sources.map { saved -> saved.values.map { it.subscription } }

    override fun observeItems(): Flow<List<MediaItem>> =
        sources.map { saved -> saved.values.flatMap { it.items } }

    override fun observePublishedSince(since: Instant): Flow<List<PublishedItem>> =
        observeItems().map { items -> items.publishedSince(since) }

    override suspend fun itemsOf(id: SourceId): List<MediaItem> = sources.value[id]?.items.orEmpty()

    override suspend fun contains(id: SourceId): Boolean = sources.value.containsKey(id)

    override suspend fun saveSource(subscription: Subscription, items: List<MediaItem>, sync: FeedSync) {
        sources.update { it + (subscription.source.id to Saved(subscription, items, sync)) }
    }

    override suspend fun saveIfSubscribed(
        subscription: Subscription,
        items: List<MediaItem>,
        sync: FeedSync,
    ): Boolean {
        val id = subscription.source.id
        return id in sources.updateAndGet { held ->
            if (id in held) held + (id to Saved(subscription, items, sync)) else held
        }
    }

    override suspend fun removeSource(id: SourceId) {
        sources.update { it - id }
    }

    override suspend fun feedSync(id: SourceId): FeedSync =
        sources.value[id]?.sync?.copy(chapterUrls = emptyMap()) ?: FeedSync.NONE

    override suspend fun knownChapters(id: SourceId): Map<MediaItemId, KnownChapters> {
        val saved = sources.value[id] ?: return emptyMap()
        return saved.items.mapNotNull { item ->
            saved.sync.chapterUrls[item.id]?.let { url -> item.id to KnownChapters(url, item.chapters) }
        }.toMap()
    }
}
