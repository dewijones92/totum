package com.dewijones92.totum.ui.kids

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CastleWindowsTest {
    private val smallest = Size(36f, 48f)
    private val largest = Size(285f, 171f)
    private val blocks = listOf(smallest, largest, Size(36f, 58f), Size(96f, 48f))

    @Test
    fun `a block has as many windows as its number`() {
        blocks.forEach { block ->
            assertEquals((1..5).toList(), (1..5).map { windowsIn(block.width, block.height, it).size })
        }
    }

    @Test
    fun `the windows stand inside the wall, clear of its teeth, its outline and each other`() {
        blocks.forEach { block ->
            val line = block.height * OUTLINE
            val wall = Rect(line, block.height * 0.25f, block.width - line, block.height - line)
            (1..5).forEach { many ->
                val windows = windowsIn(block.width, block.height, many)
                assertTrue(
                    "$many in $block",
                    windows.all { wall.contains(it.topLeft) && wall.contains(it.bottomRight) },
                )
                val touching = windows.flatMapIndexed { nth, one -> windows.drop(nth + 1).filter(one::overlaps) }
                assertEquals("$many in $block", emptyList<Rect>(), touching)
            }
        }
    }

    @Test
    fun `on the smallest screen five windows can still be told apart`() {
        val windows = windowsIn(smallest.width, smallest.height, many = 5)
        assertTrue("$windows", windows.all { it.width >= A_WINDOW && it.height >= A_WINDOW })
        val row = windows.filter { it.top == windows.first().top }
        assertTrue("$row", row.zipWithNext().all { (one, next) -> next.left - one.right >= A_GAP })
    }

    private companion object {
        const val A_WINDOW = 6f
        const val A_GAP = 4f
    }
}
