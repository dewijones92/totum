package com.dewijones92.totum.ui.common

import androidx.compose.foundation.lazy.LazyListState
import org.junit.Assert.assertEquals
import org.junit.Test

class ListPlaceTest {

    private var now = 0L
    private val list = LazyListState(firstVisibleItemIndex = 40)
    private val place = ListPlace(list) { now }

    private fun closeTheGroupAt(item: Int) = place.showNext("closing a group") { ListPlace.Top(item) }

    @Test
    fun `the list goes to the chosen item when the rows have changed and not before`() {
        place.drawn("open")
        closeTheGroupAt(3)
        place.drawn("open")
        assertEquals(40, list.firstVisibleItemIndex)

        place.drawn("closed")
        assertEquals(3, list.firstVisibleItemIndex)

        place.drawn("open again")
        assertEquals("a wish is granted once", 3, list.firstVisibleItemIndex)
    }

    @Test
    fun `a change that was not made, or came much later, moves nothing`() {
        place.drawn("open")
        closeTheGroupAt(3)
        place.forget()
        place.drawn("changed by something else")
        assertEquals(40, list.firstVisibleItemIndex)

        closeTheGroupAt(3)
        now += 6_000
        place.drawn("closed")
        assertEquals(40, list.firstVisibleItemIndex)
    }

    @Test
    fun `when the item is gone the list stays where it is`() {
        place.drawn("open")
        place.showNext("closing a group") { null }
        place.drawn("closed")
        assertEquals(40, list.firstVisibleItemIndex)
    }
}
