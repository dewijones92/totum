package com.dewijones92.totum.ui.common

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItem
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A list and the order it is in, together, so that no screen can name one order and show another. */
data class InOrder(val items: List<MediaItem>, val order: MediaSort)

/**
 * One screen's list, sorted when the list or the order changes and at no other time (ADR 271).
 *
 * A long list is compared and sorted off the main thread. A short one is not handed over: that would cost more than
 * the sort.
 */
class SortedOnce(
    private val place: String,
    private val computation: CoroutineDispatcher = Dispatchers.Default,
    private val sort: (List<MediaItem>, MediaSort) -> List<MediaItem> = { items, order -> order.apply(items) },
) {
    private class Last(val given: List<MediaItem>, val sorted: InOrder)

    @Volatile
    private var last: Last? = null

    @Volatile
    private var sorts = 0

    suspend fun of(items: List<MediaItem>, order: MediaSort): InOrder {
        last?.let { if (it.given === items && it.sorted.order == order) return it.sorted }
        return if (items.size <= SHORT) changed(items, order) else withContext(computation) { changed(items, order) }
    }

    private fun changed(items: List<MediaItem>, order: MediaSort): InOrder {
        last?.let { if (it.sorted.order == order && it.given == items) return it.sorted }
        val sorted = InOrder(sort(items, order), order)
        last = Last(items, sorted)
        sorts += 1
        if (sorts % LOG_EVERY == 0) Diag.log("sort", "📶 $place: $sorts sorts so far, the last of ${items.size} row(s)")
        return sorted
    }

    private companion object {
        const val SHORT = 200
        const val LOG_EVERY = 100
    }
}
