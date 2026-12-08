package com.dewijones92.totum.data.history.fake

import com.dewijones92.totum.data.history.HistoryEntry
import com.dewijones92.totum.data.history.PlayHistoryStore
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** In-memory [PlayHistoryStore] for tests and previews. */
public class InMemoryPlayHistoryStore(private val limit: Int = 50) : PlayHistoryStore {

    private val history = MutableStateFlow<List<HistoryEntry>>(emptyList())

    override fun observe(): Flow<List<PlayableItem>> = history.map { entries -> entries.map { it.played } }

    override fun observePlayedOn(): Flow<Map<String, PlayedOn>> = history.map { entries ->
        entries.mapNotNull { entry -> entry.on?.let { entry.played.item.id.value to it } }.toMap()
    }

    override suspend fun record(item: PlayableItem, on: PlayedOn?) {
        history.update { current ->
            (listOf(HistoryEntry(item, on)) + current.filterNot { it.played.item.id == item.item.id }).take(limit)
        }
    }

    override suspend fun clear(): List<HistoryEntry> {
        val cleared = history.value
        history.value = emptyList()
        return cleared
    }

    override suspend fun restore(entries: List<HistoryEntry>) {
        history.update { current ->
            (current + entries.filterNot { back -> current.any { it.played.item.id == back.played.item.id } })
                .take(limit)
        }
    }
}
