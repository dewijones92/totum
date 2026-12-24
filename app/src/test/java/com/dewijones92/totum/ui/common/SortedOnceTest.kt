package com.dewijones92.totum.ui.common

import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.Instant
import java.util.concurrent.Executors

/** Sorts are counted, not timed: one for each list and order, whatever else on the screen moves (ADR 271). */
class SortedOnceTest {
    private val sortedOn = mutableListOf<String>()
    private val counting = { items: List<MediaItem>, order: MediaSort ->
        sortedOn += Thread.currentThread().name.substringBefore(" @")
        order.apply(items)
    }

    private fun items(count: Int) = List(count) { n ->
        MediaItem(
            id = MediaItemId("item-$n"),
            sourceId = SourceId("source"),
            title = "Item ${(n * 31) % 97}",
            publishedAt = Instant.ofEpochSecond((n * 17L) % 101),
            duration = null,
        )
    }

    @Test
    fun `a thousand asks for one list and order sort it once`() = runBlocking {
        val sorted = SortedOnce("test", sort = counting)
        val list = items(50)

        val first = sorted.of(list, MediaSort.NEWEST)
        repeat(1_000) { assertSame(first, sorted.of(list, MediaSort.NEWEST)) }

        assertEquals(1, sortedOn.size)
    }

    @Test
    fun `a list read again with nothing changed is not sorted again`() = runBlocking {
        val sorted = SortedOnce("test", sort = counting)

        val first = sorted.of(items(500), MediaSort.NEWEST)

        assertSame(first, sorted.of(items(500), MediaSort.NEWEST))
        assertEquals(1, sortedOn.size)
    }

    @Test
    fun `a new list or a new order is sorted at once, and named with its order`() = runBlocking {
        val sorted = SortedOnce("test", sort = counting)
        val list = items(500)
        val longer = items(501)

        MediaSort.entries.forEach { order ->
            assertEquals(InOrder(order.apply(list), order), sorted.of(list, order))
            assertEquals(InOrder(order.apply(longer), order), sorted.of(longer, order))
        }

        assertEquals(MediaSort.entries.size * 2, sortedOn.size)
    }

    @Test
    fun `a long list is sorted off the thread that asked, a short one is not handed over`() {
        val main = Executors.newSingleThreadExecutor { Thread(it, "pretend-main") }.asCoroutineDispatcher()
        val work = Executors.newSingleThreadExecutor { Thread(it, "pretend-work") }.asCoroutineDispatcher()
        try {
            val sorted = SortedOnce("test", work, counting)
            runBlocking(main) {
                sorted.of(items(5_000), MediaSort.NEWEST)
                sorted.of(items(20), MediaSort.NEWEST)
            }
        } finally {
            main.close()
            work.close()
        }

        assertEquals(listOf("pretend-work", "pretend-main"), sortedOn)
    }
}
