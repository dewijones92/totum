package com.dewijones92.totum.ui.kids

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

class BenchTest {
    private val tablet = Board(wide = 930f, high = 770f)
    private val sideways = Board(wide = 650f, high = 315f)
    private val upright = Board(wide = 360f, high = 600f)

    private fun Bench.spots(board: Board, many: Int) = List(many) { board.spot(waits(it)) }

    @Test
    fun `three things stand in one row, also on a tablet`() {
        listOf(tablet, sideways, upright).forEach { board ->
            assertEquals(1, Bench(board, many = 3).spots(board, many = 3).map { it.y }.distinct().size)
        }
    }

    @Test
    fun `blocks of a tower keep their size and stand by two`() {
        val bench = Bench(tablet, many = 3, pairs = true)
        assertEquals(0.25f, bench.share)
        assertEquals(2, bench.spots(tablet, many = 3).map { it.y }.distinct().size)
    }

    private fun Bench.wrongOn(board: Board, many: Int): List<String> {
        val side = share * board.side
        val spots = spots(board, many)
        val outside = spots.filter { it.x - side / 2 < 0 || it.x + side / 2 > board.wide || it.y - side < 0 }
        val inTheScene = spots.filter { if (aside) it.x - side / 2 < room.right else it.y - side < room.bottom }
        val covered = spots.filter { one ->
            spots.any { it != one && abs(one.x - it.x) < side && abs(one.y - it.y) < side }
        }
        return (outside + inTheScene + covered).map { "one of $many at $it on $board" }
    }

    @Test
    fun `nothing on the bench covers another thing, the scene or the edge`() {
        val wrong = listOf(tablet, sideways, upright).flatMap { board ->
            (1..6).flatMap { many -> Bench(board, many).wrongOn(board, many) }
        }
        assertEquals(emptyList<String>(), wrong)
    }
}
