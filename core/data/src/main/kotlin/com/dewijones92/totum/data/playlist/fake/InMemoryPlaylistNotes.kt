package com.dewijones92.totum.data.playlist.fake

import com.dewijones92.totum.data.playlist.shared.HeldItem
import com.dewijones92.totum.data.playlist.shared.ListLink
import com.dewijones92.totum.data.playlist.shared.NewChange
import com.dewijones92.totum.data.playlist.shared.PlaylistNotes
import com.dewijones92.totum.data.playlist.shared.SharingState
import com.dewijones92.totum.data.playlist.shared.WaitingChange
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Suppress("TooManyFunctions")
public class InMemoryPlaylistNotes : PlaylistNotes {
    private val lock = Mutex()
    private val state = MutableStateFlow(SharingState())
    private val links = LinkedHashMap<String, ListLink>()
    private val held = MutableStateFlow<Map<Pair<String, String>, HeldItem>>(emptyMap())
    private val waits = MutableStateFlow<List<WaitingChange>>(emptyList())
    private var seq = 0L

    override suspend fun <T> together(work: suspend () -> T): T = lock.withLock { work() }

    override fun observeState(): Flow<SharingState> = state

    override suspend fun state(): SharingState = state.value

    override suspend fun save(state: SharingState) {
        this.state.value = state
    }

    override suspend fun links(): List<ListLink> = links.values.toList()

    override suspend fun link(link: ListLink) {
        links[link.list] = link
    }

    override suspend fun unlink(list: String) {
        links.remove(list)
        held.value = held.value.filterKeys { it.first != list }
    }

    override suspend fun held(list: String): List<HeldItem> = held.value.values.filter { it.list == list }

    override suspend fun heldAs(list: String, itemId: String): HeldItem? =
        held.value.values.firstOrNull { it.list == list && it.itemId == itemId }

    override suspend fun hold(items: List<HeldItem>) {
        held.value += items.associateBy { it.list to it.key }
    }

    override suspend fun countUnreadable(): Int = held.value.values.count { it.row == null }

    override suspend fun drop(list: String, keys: Collection<String>) {
        held.value -= keys.map { list to it }.toSet()
    }

    override fun observeOnlyOn(): Flow<Map<MediaItemId, String>> = held.map { all ->
        all.values.filter { it.key == it.itemId }
            .mapNotNull { item -> item.onlyOn?.let { MediaItemId(item.itemId) to it } }.toMap()
    }

    override suspend fun onlyOn(key: String): String? =
        held.value.values.firstOrNull { it.key == key && it.itemId == key }?.onlyOn

    override suspend fun queue(changes: List<NewChange>) {
        waits.value += changes.map { WaitingChange(++seq, it.change, it.itemId) }
    }

    override suspend fun waiting(limit: Int, upToSeq: Long): List<WaitingChange> =
        waits.value.filter { it.seq <= upToSeq }.take(limit)

    override suspend fun waitingIn(shared: String): List<WaitingChange> =
        waits.value.filter { it.change.list == shared }

    override suspend fun renameWaiting(shared: String, to: String) {
        waits.value = waits.value.map { waiting ->
            if (waiting.change.list == shared) waiting.copy(change = waiting.change.copy(list = to)) else waiting
        }
    }

    override suspend fun forgetWaiting(seqs: List<Long>) {
        val gone = seqs.toSet()
        waits.value = waits.value.filter { it.seq !in gone }
    }

    override fun observeWaiting(): Flow<Int> = waits.map { it.size }

    override suspend fun countWaiting(): Int = waits.value.size

    override suspend fun clear() {
        state.value = SharingState()
        links.clear()
        held.value = emptyMap()
        waits.value = emptyList()
    }
}
