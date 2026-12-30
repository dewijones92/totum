package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AimTest {
    private val start = Dot(0.5f, 1.6f)
    private val three = listOf(0.1f, 0.5f, 0.9f).map { Goal(Dot(it, 0.4f)) }
    private val reach = 0.3f

    private fun on(goal: Goal, share: Float, from: Dot = start) =
        Dot(from.x + (goal.at.x - from.x) * share, from.y + (goal.at.y - from.y) * share)

    private fun aim(there: Dot, goals: List<Goal> = three, from: Dot = start) = Aim.of(from, there, goals, reach)

    @Test
    fun `let go at two fifths of the way it means the goal it was carried to`() {
        three.forEachIndexed { nth, goal -> assertEquals(Aim(nth, arrived = false), aim(on(goal, share = 0.4f))) }
    }

    @Test
    fun `let go on a goal it has arrived there, right or wrong`() {
        three.forEachIndexed { nth, goal -> assertEquals(Aim(nth, arrived = true), aim(on(goal, share = 0.95f))) }
    }

    @Test
    fun `a finger that stops between two goals means neither, on the way and at the end`() {
        val between = Goal(Dot(0.3f, 0.4f))
        listOf(0.4f, 0.6f, 0.95f, 1f).forEach { share -> assertNull("at $share", aim(on(between, share))) }
    }

    @Test
    fun `a finger that has hardly moved, or goes elsewhere, means nothing`() {
        assertNull(aim(on(three[1], share = 0.05f)))
        assertNull(aim(on(three[1], share = 0.2f)))
        assertNull("down", aim(Dot(0.5f, 2f)))
        assertNull("to the side", aim(Dot(1.1f, 1.6f)))
        assertNull("far past it", aim(Dot(0.5f, -0.2f), listOf(three[1])))
    }

    @Test
    fun `passing below one goal on the way to another means the other`() {
        val near = listOf(Goal(Dot(0.42f, 1.1f)), Goal(Dot(0.8f, 1.05f)))
        val from = Dot(0.17f, 1.6f)
        val there = on(near[1], share = 0.4f, from)
        assertEquals(Aim(1, arrived = false), Aim.of(from, there, near, reach = 0.5f))
    }

    @Test
    fun `goals that stand behind one another cannot be told apart halfway`() {
        val row = listOf(0.4f, 0.8f).map { Goal(Dot(it, 1.5f)) }
        val from = Dot(1.9f, 1.55f)
        assertNull(aim(on(row[0], share = 0.4f, from), row, from))
        val oneIsFull = listOf(row[0], row[1].copy(open = false))
        assertEquals(Aim(0, arrived = false), aim(on(row[0], share = 0.4f, from), oneIsFull, from))
    }

    @Test
    fun `whoever stops on one goal may be on the way to one behind it, so it is not sure`() {
        val row = listOf(0.4f, 0.8f).map { Goal(Dot(it, 1.5f)) }
        val from = Dot(1.2f, 1.55f)
        assertEquals(Aim(1, arrived = true, sure = false), aim(row[1].at, row, from))
        assertEquals("nothing is behind it", Aim(0, arrived = true), aim(row[0].at, row, from))
        val oneIsFull = listOf(row[0].copy(open = false), row[1])
        assertEquals("what is behind it is full", Aim(1, arrived = true), aim(row[1].at, oneIsFull, from))
    }

    @Test
    fun `halfway to any goal of a row beside the bench is never a sure arrival on another`() {
        val row = listOf(0.35f, 0.9f, 1.45f).map { Goal(Dot(it, 0.8f)) }
        listOf(Dot(1.8f, 0.9f), Dot(2f, 0.6f), Dot(1.9f, 0.3f)).forEach { from ->
            row.forEachIndexed { nth, goal ->
                listOf(0.4f, 0.5f, 0.6f).forEach { share ->
                    val aim = aim(on(goal, share, from), row, from)
                    assertTrue("$aim at $share to $nth from $from", aim == null || aim.goal == nth || !aim.sure)
                }
            }
        }
    }

    @Test
    fun `what lies on a full goal is not sent to the open one beside it`() {
        val goals = listOf(three[0].copy(open = false), Goal(Dot(0.35f, 0.4f)))
        assertNull(aim(goals[0].at, goals))
    }
}
