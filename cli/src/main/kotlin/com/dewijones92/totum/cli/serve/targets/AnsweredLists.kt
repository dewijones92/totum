package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.AnsweredQueues
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetState
import java.util.UUID

/**
 * The last lists each device's phones were answered with, in memory only. The one used longest ago goes first when
 * there are more than [maxRows] rows in all. Rows that did not change are shared between the lists.
 */
internal class AnsweredLists(
    private val maxRows: Int = MAX_ROWS,
    private val newMark: () -> String = { UUID.randomUUID().toString().take(MARK_LENGTH) },
) : AnsweredQueues {
    private data class Key(val id: String, val revision: Long)
    private class Numbers(val mark: String, var newest: Long)

    private val numbers = HashMap<String, Numbers>()
    private val lists = LinkedHashMap<Key, List<TargetEntry>>(INITIAL_LISTS, LOAD, true)

    var rowsHeld = 0
        private set

    @Synchronized
    override fun rows(id: String, revision: Long): List<TargetEntry>? = lists[Key(id, revision)]

    @Synchronized
    override fun noting(state: TargetState): String {
        val id = state.target.id
        val known = numbers[id]
        if (known != null && state.revision < known.newest) {
            // Two requests at once can come here in the other order.
            if (lists[Key(id, state.revision)] == state.entries) return known.mark
            Diag.log(
                "targets",
                "dewidebug $id: its revision went back from ${known.newest} to ${state.revision}, so a number could " +
                    "come to mean two lists; it gets a new mark and phones read it in full once",
            )
            keysOf(id).forEach(::drop)
            numbers.remove(id)
        }
        val now = numbers.getOrPut(id) { Numbers(newMark(), state.revision) }
        val before = lists[Key(id, now.newest)].orEmpty()
        now.newest = state.revision
        if (lists[Key(id, state.revision)] == null && state.entries.size <= maxRows) remember(state, before)
        return now.mark
    }

    private fun remember(state: TargetState, before: List<TargetEntry>) {
        val known = before.associateBy { it.item.itemId }
        lists[Key(state.target.id, state.revision)] =
            state.entries.map { row -> known[row.item.itemId]?.takeIf { it == row } ?: row }
        rowsHeld += state.entries.size
        keysOf(state.target.id).dropLast(LISTS_A_DEVICE).forEach(::drop)
        while (rowsHeld > maxRows) drop(lists.keys.first())
    }

    private fun keysOf(id: String) = lists.keys.filter { it.id == id }

    private fun drop(key: Key) {
        rowsHeld -= lists.remove(key)?.size ?: 0
    }

    companion object {
        const val MAX_ROWS = 24_000
        const val LISTS_A_DEVICE = 8
        private const val MARK_LENGTH = 8
        private const val INITIAL_LISTS = 16
        private const val LOAD = 0.75f
    }
}
