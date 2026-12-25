package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class CopyProgressTest {

    private val told = mutableListOf<Long>()
    private val progress = CopyProgress(length = 1_000) { told += it }

    @Test
    fun `it follows what the cache holds, and tells an unchanged number again in case the last one was dropped`() {
        listOf(0L, 300L, 300L, 700L).forEach(progress::held)

        assertEquals(listOf(0L, 300L, 300L, 700L), told)
    }

    @Test
    fun `it never goes back when the cache drops a part`() {
        listOf(700L, 400L, 650L, 800L).forEach(progress::held)

        assertEquals(listOf(700L, 700L, 700L, 800L), told)
    }

    @Test
    fun `it never says the whole file, which is still to be copied and checked`() {
        listOf(990L, 999L, 1_000L).forEach(progress::held)

        assertEquals(listOf(990L, 990L, 990L), told)
    }

    @Test
    fun `a stream of a few bytes is not called whole either`() {
        CopyProgress(length = 2) { told += it }.held(2)

        assertEquals(listOf(1L), told)
    }
}
