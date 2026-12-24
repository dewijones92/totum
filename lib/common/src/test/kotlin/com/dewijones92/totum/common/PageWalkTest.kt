package com.dewijones92.totum.common

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageWalkTest {

    private val asked = mutableListOf<String?>()

    private fun pages(vararg pages: Pair<String?, Page<String>>): suspend (PageToken?) -> PageAnswer<String> {
        val byToken = pages.toMap()
        return { after ->
            asked += after?.value
            byToken[after?.value]?.let { PageAnswer.Got(it) } ?: PageAnswer.Failed("no page ${after?.value}")
        }
    }

    private suspend fun walk(
        page: suspend (PageToken?) -> PageAnswer<String>,
        from: Page<String>? = null,
        onProgress: (Int) -> Unit = {},
    ) = walkPages({ it }, page, from, onProgress)

    @Test
    fun `every page is read, each item once, in order`() = runTest {
        val found = mutableListOf<Int>()

        val walk = walk(
            pages(
                null to Page(listOf("a", "b"), PageToken("2")),
                "2" to Page(listOf("b", "c"), PageToken("3")),
                "3" to Page.last(listOf("d")),
            ),
        ) { found += it }

        assertEquals(listOf("a", "b", "c", "d"), walk.items)
        assertEquals(listOf(2, 3, 4), found)
        assertTrue(walk.whole)
    }

    @Test
    fun `it goes on from the pages already read instead of asking for them again`() = runTest {
        val walk = walk(
            pages("2" to Page.last(listOf("c"))),
            from = Page(listOf("a", "b"), PageToken("2")),
        )

        assertEquals(listOf("a", "b", "c"), walk.items)
        assertEquals(listOf<String?>("2"), asked)
        assertTrue(walk.whole)
    }

    @Test
    fun `a list already read to its end asks for nothing`() = runTest {
        val walk = walk(pages(), from = Page.last(listOf("a")))

        assertEquals(listOf("a"), walk.items)
        assertTrue(asked.isEmpty())
        assertTrue(walk.whole)
    }

    @Test
    fun `a page that fails keeps what was found, says so, and where to go on from`() = runTest {
        val walk = walk(pages(null to Page(listOf("a"), PageToken("2"))))

        assertEquals(listOf("a"), walk.items)
        assertFalse(walk.whole)
        assertEquals(PageToken("2"), walk.next)
        assertEquals("page 2 failed: no page 2", walk.stopped)
    }

    @Test
    fun `a first page that fails is not a whole empty list`() = runTest {
        val walk = walk(pages())

        assertTrue(walk.items.isEmpty())
        assertFalse(walk.whole)
    }

    @Test
    fun `a page that adds nothing new ends the walk, so an endless token cannot loop`() = runTest {
        val walk = walk(
            pages(
                null to Page(listOf("a"), PageToken("2")),
                "2" to Page(listOf("a"), PageToken("2")),
            ),
        )

        assertEquals(listOf("a"), walk.items)
        assertEquals("page 2 added nothing new", walk.stopped)
        assertFalse(walk.whole)
    }
}
