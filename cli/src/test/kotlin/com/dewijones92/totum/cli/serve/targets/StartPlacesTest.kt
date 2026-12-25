package com.dewijones92.totum.cli.serve.targets

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

class StartPlacesTest {

    @Test
    fun `changes from two threads at once lose no place`() {
        val places = StartPlaces("bar") { 0 }
        val ids = listOf("a", "b").map { name -> (0 until 1_000).map { "$name$it" } }
        val go = CountDownLatch(1)

        val threads = ids.map { mine ->
            thread {
                go.await()
                mine.forEach { places.left(it, placeMs = 60_000, lengthMs = 3_600_000, finished = false) }
            }
        }
        go.countDown()
        threads.forEach { it.join() }

        val all = ids.flatten().toSet()
        assertEquals(all, places.saved(all).map { it.itemId }.toSet())
    }
}
