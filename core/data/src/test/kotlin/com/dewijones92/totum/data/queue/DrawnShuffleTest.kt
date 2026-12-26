package com.dewijones92.totum.data.queue

import com.dewijones92.totum.data.queue.fake.QueueEditCases
import com.dewijones92.totum.data.queue.fake.ids
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import kotlin.random.Random

class DrawnShuffleTest {

    private val whole = QueueEditCases.start

    private fun withNext(vararg next: String) = whole.copy(
        entries = whole.entries.filter { it.item.item.id.value in setOf(QueueEditCases.PLAYING, *next) },
        currentIndex = 0,
    )

    private fun QueueSnapshot.after(edit: QueueEdit) = applying(edit, "a test").ids()

    private fun QueueSnapshot.seeds(changing: Boolean, edit: (Long) -> QueueEdit) =
        generateSequence(0L) { it + 1 }.filter { (after(edit(it)) != ids()) == changing }

    private fun drawing(seeds: Sequence<Long>) = object : Random() {
        private val next = seeds.iterator()
        override fun nextBits(bitCount: Int): Int = error("only whole seeds are drawn")
        override fun nextLong(): Long = next.next()
    }

    private fun QueueSnapshot.drawsPastSeedsThatChangeNothing(edit: (Long) -> QueueEdit) {
        val useless = seeds(changing = false, edit).take(3)
        val useful = seeds(changing = true, edit).first()
        val drawn = drawingAShuffle("a test", drawing(useless + useful), edit)
        assertEquals(DrawnShuffle(edit(useful), draws = 4), drawn)
        assertNotEquals(ids(), after(drawn.edit))
    }

    @Test
    fun `up next is drawn again until its order changes, with two items and with four`() {
        withNext("c", "e").drawsPastSeedsThatChangeNothing(QueueEdit::ShuffleUpNext)
        withNext("c", "d1", "d2", "e").drawsPastSeedsThatChangeNothing(QueueEdit::ShuffleUpNext)
    }

    @Test
    fun `so are the inside of a group, the order of the groups and a shuffle together`() {
        whole.drawsPastSeedsThatChangeNothing { QueueEdit.ShuffleGroup("group:d", it) }
        withNext("d1", "d2", "e").drawsPastSeedsThatChangeNothing(QueueEdit::ShuffleGroupOrder)
        whole.drawsPastSeedsThatChangeNothing {
            QueueEdit.ShuffleTogether(listOf("d1", "d2"), "together:1", "Together", it)
        }
    }

    @Test
    fun `a seed that changes the order is the only one drawn`() {
        val queue = withNext("c", "e")
        val useful = queue.seeds(changing = true, QueueEdit::ShuffleUpNext)
        assertEquals(1, queue.drawingAShuffle("a test", drawing(useful), QueueEdit::ShuffleUpNext).draws)
    }

    @Test
    fun `with one item left, or none, it draws once and goes on`() {
        listOf(withNext("e"), withNext(), QueueSnapshot()).forEach { queue ->
            assertEquals(1, queue.drawingAShuffle("a test", edit = QueueEdit::ShuffleUpNext).draws)
        }
    }

    @Test
    fun `it gives up when no seed changes the order`() {
        val queue = withNext("c", "e")
        val useless = queue.seeds(changing = false, QueueEdit::ShuffleUpNext)
        assertEquals(MOST_DRAWS, queue.drawingAShuffle("a test", drawing(useless), QueueEdit::ShuffleUpNext).draws)
    }

    @Test
    fun `shuffle and play keeps its first seed, because it is seen to play`() {
        val edit = { seed: Long -> QueueEdit.ShuffleAndPlayGroup("group:d", seed) }
        val useless = whole.seeds(changing = false, edit)
        assertEquals(1, whole.drawingAShuffle("a test", drawing(useless), edit).draws)
    }
}
