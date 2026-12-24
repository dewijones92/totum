package com.dewijones92.totum.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

class NewContentNoticeTest {

    private fun found(vararg ids: String) = ids.map { FoundLine(it, "Episode $it") }

    @Test
    fun `the first notice for a show says what was found`() {
        assertEquals(
            NewContentNotice(2, listOf("a", "b"), listOf("Episode a", "Episode b")),
            null.with(found("a", "b")),
        )
    }

    @Test
    fun `a second notice while the first is unread covers both lots, newest first`() {
        val unread = null.with(found("a", "b"))

        assertEquals(
            NewContentNotice(3, listOf("c", "a", "b"), listOf("Episode c", "Episode a", "Episode b")),
            unread.with(found("c")),
        )
    }

    @Test
    fun `an episode that is found again is counted once`() {
        val unread = null.with(found("a", "b"))

        assertEquals(3, unread.with(found("b", "c", "c")).count)
    }

    @Test
    fun `the count goes past the lines and the ids that are kept`() {
        val many = null.with((1..NewContentNotice.MAX_IDS + 10).map { FoundLine("$it", "Episode $it") })

        assertEquals(NewContentNotice.MAX_IDS + 10, many.count)
        assertEquals(NewContentNotice.MAX_IDS, many.ids.size)
        assertEquals(NewContentNotice.MAX_LINES, many.lines.size)
        assertEquals(NewContentNotice.MAX_IDS + 11, many.with(found("new")).count)
    }
}
