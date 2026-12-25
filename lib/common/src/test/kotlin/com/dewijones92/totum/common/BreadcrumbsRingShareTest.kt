package com.dewijones92.totum.common

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BreadcrumbsRingShareTest {

    @Before
    fun clear() = Breadcrumbs.clear()

    @After
    fun clearAfter() = Breadcrumbs.clear()

    private fun lines(tag: String) = Breadcrumbs.snapshot().filter { it.tag == tag }.map { it.message }

    private fun keptLines() = Breadcrumbs.snapshot().filter { it.tag in Breadcrumbs.KEPT_TAGS }

    private fun cutShortLine() = Breadcrumbs.snapshot().firstOrNull { it.tag == Breadcrumbs.RING_TAG }

    private val quiet = listOf("cast", "home", "queue", "download", "codec", "group", "targets", "trip")

    @Test
    fun `lines read back from a file are shared out as the running log shares them`() {
        val quietOnes = quiet.mapIndexed { at, tag -> Breadcrumbs.Entry(at.toLong(), tag, "the one $tag line") }
        val chatty = (1..CHATTY).map { Breadcrumbs.Entry(100L + it, "advance", "up next $it") }

        val shared = Breadcrumbs.shared(quietOnes + chatty, most = 50)

        assertEquals(50, shared.size)
        assertEquals(quiet.toSet(), shared.map { it.tag }.toSet() - "advance")
        assertEquals("up next $CHATTY", shared.last { it.tag == "advance" }.message)
    }

    @Test
    fun `one chatty tag cannot push every other tag out of the ring`() {
        quiet.forEach { Breadcrumbs.record(it, "the one $it line") }
        repeat(CHATTY) { Breadcrumbs.record("advance", "up next $it") }

        quiet.forEach { assertEquals(it, listOf("the one $it line"), lines(it)) }
        assertTrue(keptLines().size <= Breadcrumbs.KEPT_MAX_ENTRIES)
    }

    @Test
    fun `a tag over its share loses its own oldest lines first and keeps its newest`() {
        quiet.forEach { Breadcrumbs.record(it, "the one $it line") }
        repeat(CHATTY) { Breadcrumbs.record("advance", "up next $it") }

        val advance = lines("advance")
        assertEquals("up next ${CHATTY - 1}", advance.last())
        assertFalse("the oldest advance line was kept", "up next 0" in advance)
        assertEquals(
            "every line kept is the newest, in order",
            (CHATTY - advance.size until CHATTY).map { "up next $it" },
            advance,
        )
    }

    @Test
    fun `two chatty tags settle at an equal share and a quiet tag keeps every line`() {
        repeat(5) { Breadcrumbs.record("cast", "quiet $it") }
        repeat(CHATTY) {
            Breadcrumbs.record("advance", "a$it")
            Breadcrumbs.record("download", "d$it")
        }

        assertEquals(5, lines("cast").size)
        val advance = lines("advance").size
        val download = lines("download").size
        assertTrue("advance=$advance download=$download", kotlin.math.abs(advance - download) <= 1)
        assertEquals(Breadcrumbs.KEPT_MAX_ENTRIES, keptLines().size)
    }

    @Test
    fun `a tag alone may fill the whole ring`() {
        repeat(CHATTY) { Breadcrumbs.record("advance", "a$it") }

        assertEquals(Breadcrumbs.KEPT_MAX_ENTRIES, lines("advance").size)
        assertEquals("a${CHATTY - 1}", lines("advance").last())
    }

    @Test
    fun `a tag that arrives late still gets its share back from the tag that was filling the ring`() {
        repeat(CHATTY) { Breadcrumbs.record("advance", "a$it") }
        repeat(40) { Breadcrumbs.record("download", "d$it") }

        assertEquals("the late tag lost nothing", 40, lines("download").size)
        assertEquals(Breadcrumbs.KEPT_MAX_ENTRIES, keptLines().size)
    }

    @Test
    fun `nothing is said when nothing was dropped`() {
        repeat(30) { Breadcrumbs.record("advance", "a$it") }

        assertNull(cutShortLine())
    }

    @Test
    fun `one counted line says how many were dropped and from which tag, at the top of the ring`() {
        quiet.forEach { Breadcrumbs.record(it, "the one $it line") }
        repeat(CHATTY) { Breadcrumbs.record("advance", "up next $it") }

        val said = Breadcrumbs.snapshot().filter { it.tag == Breadcrumbs.RING_TAG }
        assertEquals(1, said.size)
        val line = said.single().message
        val dropped = CHATTY + quiet.size - Breadcrumbs.KEPT_MAX_ENTRIES
        assertTrue(line, "$dropped line(s)" in line)
        assertTrue(line, "advance=$dropped" in line)
        assertEquals(
            "it reads first, before the lines it is about",
            Breadcrumbs.RING_TAG,
            Breadcrumbs.snapshot().first().tag,
        )
    }

    @Test
    fun `drops from two tags are each counted`() {
        repeat(CHATTY) {
            Breadcrumbs.record("advance", "a$it")
            Breadcrumbs.record("download", "d$it")
        }

        val line = cutShortLine()!!.message
        assertTrue(line, "advance=" in line && "download=" in line)
    }

    @Test
    fun `restoring a trail does not carry the old counted line into the new one`() {
        val before = listOf(
            Breadcrumbs.Entry(1_000, Breadcrumbs.RING_TAG, "kept log ring: 5 line(s) were dropped"),
            Breadcrumbs.Entry(2_000, "cast", "a cast line"),
        )

        Breadcrumbs.restore(before)

        assertNull(cutShortLine())
        assertEquals(listOf("${Breadcrumbs.BEFORE_RESTART}a cast line"), lines("cast"))
    }

    @Test
    fun `clearing forgets what was dropped`() {
        repeat(CHATTY) { Breadcrumbs.record("advance", "a$it") }
        Breadcrumbs.clear()
        repeat(10) { Breadcrumbs.record("advance", "b$it") }

        assertNull(cutShortLine())
    }

    @Test
    fun `one line from a clock that was a day ahead does not push out the others`() {
        val lines = List(5) { Breadcrumbs.Entry(1_000L + it, "queue", "q$it") } +
            Breadcrumbs.Entry(2_000L + DAY_MS, "cast", "from tomorrow")

        assertEquals(lines.toSet(), Breadcrumbs.shared(lines, most = 100).toSet())
    }

    private companion object {
        const val DAY_MS = 86_400_000L
        const val CHATTY = 5_000
    }
}
