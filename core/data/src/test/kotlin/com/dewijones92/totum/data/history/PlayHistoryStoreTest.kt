package com.dewijones92.totum.data.history

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayHistoryStoreTest {

    private fun video(id: String) = PlayableItem(
        item = MediaItem(MediaItemId(id), SourceId("ch"), id, publishedAt = null, duration = null),
        handle = PlayHandle.Video(HttpUrl.of("https://youtube.com/watch?v=$id")),
    )

    private suspend fun ids(store: InMemoryPlayHistoryStore) =
        store.observe().first().map { it.item.id.value }

    @Test
    fun `most-recently-played comes first`() = runTest {
        val store = InMemoryPlayHistoryStore()
        store.record(video("a"))
        store.record(video("b"))
        assertEquals(listOf("b", "a"), ids(store))
    }

    @Test
    fun `replaying an item moves it to the front without duplicating`() = runTest {
        val store = InMemoryPlayHistoryStore()
        store.record(video("a"))
        store.record(video("b"))
        store.record(video("a"))
        assertEquals(listOf("a", "b"), ids(store))
    }

    @Test
    fun `a play recorded at an earlier time sits at that time, below a newer play`() = runTest {
        var now = 10_000L
        val store = InMemoryPlayHistoryStore(clock = { now })
        store.record(video("early"), atMs = 1_000)
        store.record(video("newer"))
        store.record(video("older"), atMs = 5_000)
        assertEquals(listOf("newer", "older", "early"), ids(store))
    }

    @Test
    fun `an older play of an item already there with a newer time keeps that entry and its device`() = runTest {
        val store = InMemoryPlayHistoryStore(clock = { 10_000L })
        store.record(video("a"), PlayedOn("phone", "This phone"), atMs = 8_000)
        store.record(video("b"), atMs = 9_000)
        store.record(video("a"), PlayedOn("lg-tv", "LG TV"), atMs = 2_000)
        assertEquals(listOf("b", "a"), ids(store))
        assertEquals(PlayedOn("phone", "This phone"), store.observePlayedOn().first()["a"])
    }

    @Test
    fun `a newer play of an item replaces its older entry and its device`() = runTest {
        val store = InMemoryPlayHistoryStore(clock = { 10_000L })
        store.record(video("a"), PlayedOn("phone", "This phone"), atMs = 2_000)
        store.record(video("b"), atMs = 5_000)
        store.record(video("a"), PlayedOn("lg-tv", "LG TV"), atMs = 8_000)
        assertEquals(listOf("a", "b"), ids(store))
        assertEquals(PlayedOn("lg-tv", "LG TV"), store.observePlayedOn().first()["a"])
    }

    @Test
    fun `a time ahead of now is clamped to now so it cannot outrank a later real play`() = runTest {
        var now = 10_000L
        val store = InMemoryPlayHistoryStore(clock = { now })
        store.record(video("skewed"), atMs = 99_000)
        now = 20_000
        store.record(video("real"))
        assertEquals(listOf("real", "skewed"), ids(store))
    }

    @Test
    fun `history is capped at the limit, dropping the oldest`() = runTest {
        val store = InMemoryPlayHistoryStore(limit = 2)
        store.record(video("a"))
        store.record(video("b"))
        store.record(video("c"))
        assertEquals(listOf("c", "b"), ids(store))
    }

    @Test
    fun `clear empties the history`() = runTest {
        val store = InMemoryPlayHistoryStore()
        store.record(video("a"))
        store.clear()
        assertTrue(ids(store).isEmpty())
    }

    @Test
    fun `clearing hands back what was there, most recent first`() = runTest {
        val store = InMemoryPlayHistoryStore()
        store.record(video("a"))
        store.record(video("b"))

        val cleared = store.clear()

        assertEquals(listOf("b", "a"), cleared.map { it.played.item.id.value })
        assertTrue(ids(store).isEmpty())
    }

    private val tv = PlayedOn("target-tv", "📺 LG TV")

    @Test
    fun `a play remembers the device it was on`() = runTest {
        val store = InMemoryPlayHistoryStore()
        store.record(video("a"), tv)
        store.record(video("b"))

        assertEquals(mapOf("a" to tv), store.observePlayedOn().first())
    }

    @Test
    fun `replaying an item on another device replaces the old device`() = runTest {
        val store = InMemoryPlayHistoryStore()
        val phone = PlayedOn("phone", "📱 This phone")
        store.record(video("a"), tv)
        store.record(video("a"), phone)

        assertEquals(mapOf("a" to phone), store.observePlayedOn().first())
    }

    @Test
    fun `undoing a clear keeps each entry's device`() = runTest {
        val store = InMemoryPlayHistoryStore()
        store.record(video("a"), tv)
        store.record(video("b"))

        store.restore(store.clear())

        assertEquals(listOf("b", "a"), ids(store))
        assertEquals(mapOf("a" to tv), store.observePlayedOn().first())
    }

    @Test
    fun `a play recorded without a device shows none`() = runTest {
        val store = InMemoryPlayHistoryStore()
        store.record(video("old"))

        assertTrue(store.observePlayedOn().first().isEmpty())
    }

    @Test
    fun `restoring puts the cleared history back in its old order`() = runTest {
        val store = InMemoryPlayHistoryStore()
        listOf("a", "b", "c").forEach { store.record(video(it)) }

        store.restore(store.clear())

        assertEquals(listOf("c", "b", "a"), ids(store))
    }

    @Test
    fun `what was played during the undo window stays in front and is not duplicated`() = runTest {
        val store = InMemoryPlayHistoryStore()
        listOf("a", "b", "c").forEach { store.record(video(it)) }
        val cleared = store.clear()
        store.record(video("x"))
        store.record(video("b"))

        store.restore(cleared)

        assertEquals(listOf("b", "x", "c", "a"), ids(store))
    }

    @Test
    fun `restoring never takes the history past its cap`() = runTest {
        val store = InMemoryPlayHistoryStore(limit = 3)
        listOf("a", "b", "c").forEach { store.record(video(it)) }
        val cleared = store.clear()
        store.record(video("x"))
        store.record(video("y"))

        store.restore(cleared)

        assertEquals(listOf("y", "x", "c"), ids(store))
    }

    @Test
    fun `a learned fact fills the row where it stands and never replaces what it said`() = runTest {
        val store = InMemoryPlayHistoryStore()
        store.record(video("a"))
        store.record(video("b").let { it.copy(item = it.item.copy(viewsText = "1K views")) })

        store.learnFacts(video("a").item.copy(viewsText = "24K views"))
        store.learnFacts(video("b").item.copy(viewsText = "9M views"))

        assertEquals(listOf("b", "a"), ids(store))
        assertEquals(listOf("1K views", "24K views"), store.observe().first().map { it.item.viewsText })
    }
}
