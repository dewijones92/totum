package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldTest {
    private val all = Language.entries.toSet()
    private val find = Skill.of(Game.FIND, Language.WELSH)
    private val count = Skill.of(Game.COUNT, Language.ENGLISH)

    private val some = Progress()
        .set(find, Step.FOURTH).hold(find, true)
        .set(count, Step.FIFTH)
        .resize(Movement.DRAG, Step.THIRD, all).holdSize(Movement.DRAG, true, all)
        .resize(Movement.WIPE, Step.SIXTH, all)

    @Test
    fun `only what a grown-up holds is written down, of the games and of the story alike`() {
        assertEquals(Held(mapOf(find.key to Step.FOURTH), mapOf(Movement.DRAG to Step.THIRD)), some.held())
        val text = Held.encode(some.held())
        listOf("SIXTH", "FIFTH", "wipe", "WIPE", count.key).forEach { assertFalse(it, it in text) }
        assertEquals(some.held(), Held.decode(text))
    }

    @Test
    fun `on another device it is held again at the same place, and the rest is as it was there`() {
        val there = Progress().set(count, Step.SECOND).entering(Stop.BRIDGE, all)
        val back = there.holding(some.held(), all)
        assertEquals(some.held(), back.held())
        assertEquals(Step.FOURTH, back.level(find).step)
        assertEquals(Step.SECOND, back.level(count).step)
        assertEquals("a hold wins over a place that was begun", Step.THIRD, back.sizeIn(Stop.BRIDGE, all))
        assertEquals(Step.FIRST, back.size(Movement.WIPE, all).step)
    }

    @Test
    fun `what was held there and is not in the backup moves again, and keeps its place`() {
        val back = some.holding(Held(), all)
        assertEquals(Held(), back.held())
        assertEquals(Step.FOURTH, back.level(find).step)
        assertEquals(Step.THIRD, back.size(Movement.DRAG, all).step)
    }

    @Test
    fun `the example the page shows never gets smaller with the size, and is another at the top`() {
        Movement.entries.forEach { movement ->
            val shown = Step.entries.map(movement::example)
            assertEquals("$movement", shown.sorted(), shown)
            assertTrue("$movement $shown", shown.first() < shown.last())
        }
    }
}
