package com.dewijones92.totum.data.history.fake

import com.dewijones92.totum.data.history.HistoryEntry
import com.dewijones92.totum.data.history.PlayHistoryStore
import com.dewijones92.totum.data.history.PlayTimes
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.fillingSilenceFrom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** In-memory [PlayHistoryStore] for tests and previews. */
public class InMemoryPlayHistoryStore(
    private val limit: Int = 50,
    private val clock: () -> Long = System::currentTimeMillis,
) : PlayHistoryStore {

    private data class Held(val entry: HistoryEntry, val atMs: Long)

    private val history = MutableStateFlow<List<Held>>(emptyList())

    override fun observe(): Flow<List<PlayableItem>> = history.map { held -> held.map { it.entry.played } }

    override fun observePlayedOn(): Flow<Map<String, PlayedOn>> = history.map { held ->
        held.mapNotNull { h -> h.entry.on?.let { h.entry.played.item.id.value to it } }.toMap()
    }

    override suspend fun record(item: PlayableItem, on: PlayedOn?, atMs: Long?) {
        history.update { current ->
            val existing = current.firstOrNull { it.entry.played.item.id == item.item.id }
            val at = PlayTimes.stamp(item.item.id.value, existing?.atMs, atMs, clock()) ?: return@update current
            val others = current.filterNot { it.entry.played.item.id == item.item.id }
            val place = others.indexOfFirst { it.atMs <= at }.let { if (it < 0) others.size else it }
            (others.take(place) + Held(HistoryEntry(item, on), at) + others.drop(place)).take(limit)
        }
    }

    override suspend fun clear(): List<HistoryEntry> {
        val cleared = history.value.map { it.entry }
        history.value = emptyList()
        return cleared
    }

    override suspend fun restore(entries: List<HistoryEntry>) {
        history.update { current ->
            val first = (current.minOfOrNull { it.atMs } ?: (clock() + 1)) - 1
            val back = entries.filterNot { back -> current.any { it.entry.played.item.id == back.played.item.id } }
                .mapIndexed { index, entry -> Held(entry, first - index) }
            (current + back).take(limit)
        }
    }

    override suspend fun learnFacts(resolved: MediaItem) {
        history.update { current -> current.map { it.learning(resolved) } }
    }

    private fun Held.learning(resolved: MediaItem): Held {
        val played = entry.played
        if (played.item.id != resolved.id) return this
        return copy(entry = entry.copy(played = played.copy(item = played.item.fillingSilenceFrom(resolved))))
    }
}
