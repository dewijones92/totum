package com.dewijones92.totum.common

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

class SafeCopyTest {

    /** A concurrent set whose only entry is removed between the question for its size and the first look. */
    private class EmptiedAfterItsSize : java.util.AbstractCollection<String>() {
        override val size: Int get() = 1

        override fun iterator(): MutableIterator<String> = mutableListOf<String>().iterator()
    }

    @Test
    fun `the only entry may go while it is copied`() {
        assertEquals(emptyList<String>(), EmptiedAfterItsSize().safeCopy())
    }

    @Test
    fun `a copy stays as it was`() {
        val changing = ConcurrentHashMap(mapOf("one" to 1, "two" to 2))
        val copy = changing.keys.safeCopy()

        changing.clear()

        assertEquals(setOf("one", "two"), copy.toSet())
    }
}
