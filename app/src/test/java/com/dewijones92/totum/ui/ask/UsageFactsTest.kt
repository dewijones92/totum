package com.dewijones92.totum.ui.ask

import com.dewijones92.totum.stats.ListenKind
import com.dewijones92.totum.stats.StatEvent
import com.dewijones92.totum.stats.UseKind
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class UsageFactsTest {

    private fun listen(at: Long) = StatEvent.Listen(
        at = at,
        playId = "p$at",
        itemId = "i$at",
        title = "t$at",
        kind = ListenKind.VIDEO,
        heardMs = 40_000,
    )

    @Test
    fun `only the newest listens are kept, whatever order they are read in, and all are counted`() {
        val facts = UsageFacts()

        (1L..3_500L).shuffled(Random(1)).forEach { facts.take(listen(it)) }

        assertEquals((3_500L downTo 501L).toList(), facts.listens.map { it.atMs })
        assertEquals(3_500, facts.listensInAll)
    }

    @Test
    fun `other events are kept by kind, so one busy kind cannot push out another`() {
        val facts = UsageFacts()

        repeat(500) { facts.take(StatEvent.AppUse(1_000L + it, UseKind.SEARCH)) }
        facts.take(StatEvent.AppUse(1, UseKind.PIN))

        assertEquals(mapOf("use:search" to 200, "use:pin" to 1), facts.stats.groupingBy { it.type }.eachCount())
        assertEquals(501, facts.statsInAll)
    }

    @Test
    fun `of events from the same moment the first ones written are kept, in that order`() {
        val newest = Newest<String>(2)

        listOf("a", "b", "c").forEach { name -> newest.offer(7) { name } }

        assertEquals(listOf("a", "b"), newest.newestFirst())
    }
}
