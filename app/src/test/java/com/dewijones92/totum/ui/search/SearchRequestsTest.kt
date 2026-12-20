package com.dewijones92.totum.ui.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRequestsTest {

    @Test
    fun `a request is pending until consumed`() {
        SearchRequests.request("gruffalo", via = "test")

        assertEquals("gruffalo", SearchRequests.requested.value?.query)

        SearchRequests.consumed()
        assertNull(SearchRequests.requested.value)
    }

    @Test
    fun `asking for the same words twice makes two requests, not one`() {
        SearchRequests.request("gruffalo", via = "test")
        val first = SearchRequests.requested.value
        SearchRequests.consumed()

        SearchRequests.request("gruffalo", via = "test")
        val second = SearchRequests.requested.value

        assertEquals(first?.query, second?.query)
        assertNotEquals(first?.id, second?.id)
        // Ids only ever rise within a process, and start from the current time
        // rather than from one: the applied id is saved across process death,
        // so a fresh process must never hand out an id an earlier one used.
        assertTrue(second!!.id > first!!.id)
        assertTrue(first.id > 1_000_000L)
        SearchRequests.consumed()
    }

    @Test
    fun `a query with line breaks arrives as a single line`() {
        SearchRequests.request("in our\ntime", via = "test")

        assertEquals("in our time", SearchRequests.requested.value?.query)
        SearchRequests.consumed()
    }
}
