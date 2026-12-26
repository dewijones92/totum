package com.dewijones92.totum.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRequestsTest {

    @Test
    fun `a request is pending until consumed`() {
        SearchRequests.request("grumbark", via = "test")

        assertEquals("grumbark", SearchRequests.requested.value?.query)

        SearchRequests.consumed()
        assertNull(SearchRequests.requested.value)
    }

    @Test
    fun `asking for the same words twice makes two requests, not one`() {
        SearchRequests.request("grumbark", via = "test")
        val first = SearchRequests.requested.value
        SearchRequests.consumed()

        SearchRequests.request("grumbark", via = "test")
        val second = SearchRequests.requested.value

        assertEquals(first?.query, second?.query)
        assertNotEquals(first?.id, second?.id)
        // Ids only ever rise within a process.
        assertTrue(second!!.id > first!!.id)
        SearchRequests.consumed()
    }

    @Test
    fun `ids handed out by another process do not collide with this one's`() {
        // The restoration case in miniature: the applied id is saved across
        // process death, so the ids a dead process used must not be handed
        // out again by its replacement. Each process draws its own salt;
        // two processes with different salts share no ids at all.
        val earlierProcess = RequestIds(salt = 111)
        val thisProcess = RequestIds(salt = 222)

        val earlierIds = (1..3).map { earlierProcess.next() }
        val thisIds = (1..3).map { thisProcess.next() }

        assertTrue(earlierIds.intersect(thisIds).isEmpty())
    }

    @Test
    fun `a query with line breaks arrives as a single line`() {
        SearchRequests.request("in our\ntent", via = "test")

        assertEquals("in our tent", SearchRequests.requested.value?.query)
        SearchRequests.consumed()
    }
}
