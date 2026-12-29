package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.control.CastControl

/** What the device was given to play, and which of it plays now. Not safe across threads: the bridge locks. */
internal class NearbyItems<T : Any>(private val metaOf: (T) -> NearbyItemMeta) {
    var all: List<T> = emptyList()
        private set
    var index: Int = 0
        private set

    val current: T? get() = all.getOrNull(index)
    val next: T? get() = all.getOrNull(index + 1)
    val meta: NearbyItemMeta? get() = current?.let(metaOf)

    fun set(items: List<T>, at: Int) {
        all = items.toList()
        index = at.coerceIn(0, all.lastIndex.coerceAtLeast(0))
    }

    /** Whether another item is current now. */
    fun jumpTo(at: Int): Boolean = (at != index && at in all.indices).also { if (it) index = at }

    fun add(more: List<T>) {
        all = all + more
    }

    /** Whether the current one is gone. What is dropped before or after it changes nothing that plays. */
    fun remove(from: Int, until: Int): Boolean {
        val before = all.size
        all = all.filterIndexed { at, _ -> at !in from until until }
        val isGone = index in from until until
        when {
            isGone -> index = from.coerceIn(0, all.lastIndex.coerceAtLeast(0))
            index >= until -> index -= before - all.size
        }
        return isGone
    }
}

/** Where the one that follows is made ready while another plays. */
internal class MakesReady<T>(
    val forgets: () -> Unit = {},
    val makes: (T, CastControl) -> Unit = { _, _ -> },
)
