package com.dewijones92.totum.ui.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BenchTest {
    private val tablet = Board(wide = 930f, high = 770f)
    private val sideways = Board(wide = 650f, high = 315f)
    private val upright = Board(wide = 360f, high = 600f)
    private val nearlySquare = Board(wide = 313f, high = 304f)

    private fun Bench.spots(board: Board, many: Int) = List(many) { board.spot(waits(it)) }

    @Test
    fun `three things stand in one row, also on a tablet`() {
        listOf(tablet, sideways, upright).forEach { board ->
            assertEquals(1, Bench(board, many = 3).spots(board, many = 3).map { it.y }.distinct().size)
        }
    }

    private fun everyTower() = listOf(tablet, sideways, upright, nearlySquare).flatMap { board ->
        (3..5).map { floors -> Triple(board, floors, Bench(board, floors, low = true)) }
    }

    @Test
    fun `low blocks lie beside their tower on every board, clear of it and of each other`() {
        everyTower().forEach { (board, floors, bench) ->
            val (wide, tall) = bench.piece.width to bench.piece.height
            val spots = bench.spots(board, floors)
            assertTrue("$board", spots.all { it.x - wide / 2 >= bench.room.right && it.x + wide / 2 <= board.wide })
            assertTrue("$board", spots.all { it.y - tall >= 0 && it.y <= board.high })
            val covered = spots.flatMapIndexed { nth, one ->
                spots.drop(nth + 1).filter { abs(it.x - one.x) < wide && abs(it.y - one.y) < tall }
            }
            assertEquals("$board", emptyList<Any>(), covered)
        }
    }

    @Test
    fun `a tower of low blocks fits its room and each block is large enough for a finger`() {
        everyTower().forEach { (board, floors, bench) ->
            assertTrue("$board", bench.piece.width <= bench.room.width)
            assertTrue("$board", bench.piece.height * floors < board.high * 0.8f)
            assertTrue("$floors on $board: ${bench.piece}", bench.piece.height >= A_FINGER)
        }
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

    private companion object {
        const val A_FINGER = 48f
    }
}
