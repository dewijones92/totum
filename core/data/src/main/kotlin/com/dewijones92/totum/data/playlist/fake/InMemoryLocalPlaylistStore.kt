package com.dewijones92.totum.data.playlist.fake

import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.data.playlist.RemovedPlaylist
import com.dewijones92.totum.data.playlist.shared.OwnPlaylists
import com.dewijones92.totum.domain.CollectionMember
import com.dewijones92.totum.domain.LocalPlaylist
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.domain.asMember
import com.dewijones92.totum.domain.fillingSilenceFrom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** In-memory [LocalPlaylistStore] for tests and previews. Two that share need an [idPrefix] each. */
@Suppress("TooManyFunctions")
public class InMemoryLocalPlaylistStore(private val idPrefix: String = "pl-") : OwnPlaylists {

    private data class Entry(
        val name: String,
        val items: List<PlayableItem>,
        val createdAt: Long,
        val places: Map<MediaItemId, Long> = emptyMap(),
    )

    private val playlists = MutableStateFlow<Map<String, Entry>>(emptyMap())
    private var nextId = 0
    private var clock = 0L

    override fun observePlaylists(): Flow<List<LocalPlaylist>> = playlists.map(::listsIn)

    override suspend fun lists(): List<LocalPlaylist> = listsIn(playlists.value)

    override suspend fun items(id: PlaylistId): List<PlayableItem> = playlists.value[id.value]?.items.orEmpty()

    private fun listsIn(map: Map<String, Entry>): List<LocalPlaylist> =
        map.entries.reversed().map { (id, e) -> LocalPlaylist(PlaylistId(id), e.name, e.items.size, e.createdAt) }

    override fun observeItems(id: PlaylistId): Flow<List<PlayableItem>> =
        playlists.map { it[id.value]?.items.orEmpty() }

    override fun observeMembers(): Flow<Map<PlaylistId, List<CollectionMember>>> = playlists.map { map ->
        map.entries.associate { (id, entry) -> PlaylistId(id) to entry.items.map { it.asMember } }
    }

    override suspend fun create(name: String): PlaylistId {
        val id = "$idPrefix${nextId++}"
        playlists.update { it + (id to Entry(name, emptyList(), clock++)) }
        return PlaylistId(id)
    }

    override suspend fun ensure(id: PlaylistId, name: String) {
        playlists.update { if (id.value in it) it else it + (id.value to Entry(name, emptyList(), clock++)) }
    }

    override suspend fun rename(id: PlaylistId, name: String) {
        playlists.update { map -> map[id.value]?.let { map + (id.value to it.copy(name = name)) } ?: map }
    }

    override suspend fun delete(id: PlaylistId): RemovedPlaylist? {
        val entry = playlists.value[id.value] ?: return null
        playlists.update { it - id.value }
        return RemovedPlaylist(id, entry.name, entry.createdAt, entry.items)
    }

    override suspend fun restore(removed: RemovedPlaylist) {
        playlists.update { map ->
            if (removed.id.value in map) return@update map
            val older = map.entries.filter { it.value.createdAt < removed.createdAtEpochMs }
            val newer = map.entries.filter { it.value.createdAt >= removed.createdAtEpochMs }
            buildMap {
                older.forEach { put(it.key, it.value) }
                put(removed.id.value, Entry(removed.name, removed.items, removed.createdAtEpochMs))
                newer.forEach { put(it.key, it.value) }
            }
        }
    }

    override suspend fun addItem(id: PlaylistId, item: PlayableItem): Boolean {
        val before = playlists.getAndUpdate { map ->
            val entry = map[id.value]?.takeUnless { it.holds(item) } ?: return@getAndUpdate map
            map + (id.value to entry.copy(items = entry.items + item))
        }
        return before[id.value]?.holds(item) == false
    }

    private fun Entry.holds(item: PlayableItem) = items.any { it.item.id == item.item.id }

    override suspend fun insertItem(id: PlaylistId, item: PlayableItem, at: Int) {
        playlists.update { map ->
            val entry = map[id.value] ?: return@update map
            if (entry.items.any { it.item.id == item.item.id }) return@update map
            val slot = at.coerceIn(0, entry.items.size)
            map + (id.value to entry.copy(items = entry.items.take(slot) + item + entry.items.drop(slot)))
        }
    }

    override suspend fun removeItem(id: PlaylistId, itemId: MediaItemId) {
        playlists.update { map ->
            val entry = map[id.value] ?: return@update map
            map + (id.value to entry.copy(items = entry.items.filterNot { it.item.id == itemId }))
        }
    }

    override suspend fun learnFacts(resolved: MediaItem) {
        playlists.update { map ->
            map.mapValues { (_, entry) -> entry.copy(items = entry.items.map { it.learning(resolved) }) }
        }
    }

    /** Placed items by their numbers; one without a number stays behind the one it stood behind. */
    override suspend fun place(id: PlaylistId, itemId: MediaItemId, place: Long) {
        playlists.update { map ->
            val entry = map[id.value] ?: return@update map
            val places = entry.places + (itemId to place)
            var last = Long.MIN_VALUE
            val ranked = entry.items.map { item ->
                last = places[item.item.id] ?: last
                last to item
            }
            map + (id.value to entry.copy(items = ranked.sortedBy { it.first }.map { it.second }, places = places))
        }
    }

    override suspend fun itemsOf(id: PlaylistId, itemIds: List<MediaItemId>): List<PlayableItem> {
        val wanted = itemIds.toSet()
        return playlists.value[id.value]?.items.orEmpty().filter { it.item.id in wanted }
    }

    private fun PlayableItem.learning(resolved: MediaItem): PlayableItem =
        if (item.id == resolved.id) copy(item = item.fillingSilenceFrom(resolved)) else this
}
