package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryTest {
    private val birthday = Chapter.BIRTHDAY

    private fun Voyage.goesOn(stops: Int) = (1..stops).fold(this) { now, _ -> now.finished(now.train, now.luggage) }

    private fun learnt() = Lesson.entries.fold(Voyage(), Voyage::learnt)

    @Test
    fun `the lessons come one after another and are left where they were`() {
        assertEquals(Lesson.FLOWERS, Voyage().lesson)
        val some = Voyage().learnt(Lesson.FLOWERS).learnt(Lesson.FLOWERS)
        assertEquals(Lesson.CLOUDS, Voyage.decode(Voyage.encode(some)).lesson)
        assertNull(learnt().lesson)
        assertNull("the next round does not begin with them", learnt().goesOn(Stop.entries.size).lesson)
    }

    @Test
    fun `whoever played before the story came meets the beginning once and keeps everything`() {
        val old = """{"ride":2,"train":"FLIGHT","stickers":["PATCH","BAKERY","FLIGHT","PARTY"],"candles":4}"""
        val voyage = Voyage.decode(old)
        assertEquals(Lesson.FLOWERS, voyage.lesson)
        assertEquals("the first round through all worlds", 0, voyage.ride)
        assertEquals("other animals wait there now", 3, voyage.patchesPlayed)
        assertEquals(1f, voyage.coloured(birthday))
        assertEquals("nothing that was met is lost", Album.page(birthday).toSet(), Album.met(voyage, birthday))
        assertEquals(emptySet<Keepsake>(), Album.met(voyage, Chapter.VALLEY))
    }

    @Test
    fun `every place colours its share, the first drops are the child's, and nothing is ever taken back`() {
        val shares = (0..6).map { learnt().goesOn(it).coloured(birthday) }
        assertEquals(listOf(0.2f, 0.25f, 0.5f, 0.75f, 1f, 1f, 1f), shares)
        assertEquals("before the drops", 0f, Voyage().coloured(birthday))
        val rainbow = learnt().goesOn(4).rainbow
        assertEquals(Voyage.COLOURS, rainbow.size)
        assertEquals("only what was played has its colour", listOf(1f, 0f, 0f, 0f, 0f, 0f), rainbow)
    }

    @Test
    fun `a chapter opens once a ride, and only where the train stands`() {
        val voyage = learnt()
        assertTrue(voyage.beginsAt(Stop.PATCH))
        assertFalse(voyage.toldOf(birthday).beginsAt(Stop.PATCH))
        assertFalse(voyage.goesOn(1).beginsAt(Stop.PATCH))
        assertTrue("the next chapter has a beginning too", voyage.toldOf(birthday).goesOn(4).beginsAt(Stop.DIG))
        val round = voyage.toldOf(birthday).goesOn(Stop.entries.size)
        assertTrue("the next round is told again", round.beginsAt(Stop.PATCH))
    }

    @Test
    fun `a grown-up can put the train anywhere, and nobody is said to have been met there`() {
        val opened = learnt().openedAt(Stop.PARTY)
        assertTrue(birthday.stops.all(opened::open))
        assertEquals(emptySet<Stop>(), opened.stickers)
        assertEquals(emptySet<Keepsake>(), Album.met(opened, birthday))
    }

    @Test
    fun `putting the train somewhere takes nobody out of the album and adds nobody who was never met`() {
        val met = Album.met(learnt().goesOn(1), birthday)
        assertEquals(met, Album.met(learnt().goesOn(1).openedAt(Stop.PATCH), birthday))
        val secondRide = learnt().goesOn(Stop.entries.size)
        val opened = Voyage.decode(Voyage.encode(secondRide.openedAt(Stop.BAKERY)))
        assertEquals(Album.met(secondRide, birthday), Album.met(opened, birthday))
        val later = opened.goesOn(Stop.entries.size - 1).goesOn(1)
        assertEquals("who comes next is who gets on", 2, later.patchesPlayed)
        assertTrue(Album.met(later, birthday).size > Album.met(opened, birthday).size)
    }

    @Test
    fun `the album fills with who came along and what was made`() {
        val sizes = (0..4).map { Album.met(learnt().goesOn(it), birthday).size }
        assertEquals(sizes.sorted(), sizes)
        assertEquals(0, sizes.first())
        val words = Album.met(learnt().goesOn(1), birthday).map { it.word.value }.toSet()
        assertEquals(setOf("hen", "cow", "pumpkin"), words)
        val all = learnt().goesOn(2 * Stop.entries.size + 1)
        Chapter.entries.forEach { assertEquals("$it", Album.page(it).toSet(), Album.met(all, it)) }
    }

    @Test
    fun `everything in the album says a word`() {
        Chapter.entries.flatMap(Album::page).forEach { Words[it.word] }
        assertEquals(12, Album.page(birthday).size)
        Chapter.entries.forEach { chapter -> assertTrue("$chapter", Album.page(chapter).size >= 8) }
    }

    @Test
    fun `Mango does the first of each and the child the rest`() {
        Lesson.entries.forEach { lesson ->
            val begun = FirstSteps(lesson)
            assertTrue(begun.mangoDoes)
            val mine = begun.touch(checkNotNull(begun.asked))
            assertFalse("$lesson leaves nothing for the child", mine.mangoDoes || mine.finished)
            val done = (1..lesson.things).fold(begun) { now, _ -> now.asked?.let(now::touch) ?: now }
            assertTrue(done.finished)
        }
    }

    @Test
    fun `flowers open in any order, and only a word that was not asked for is a miss`() {
        assertEquals(setOf(2), FirstSteps(Lesson.FLOWERS).touch(2).done)
        assertEquals(1, FirstSteps(Lesson.WORD).touch(1).misses)
        assertEquals(FirstSteps(Lesson.WORD, setOf(0)), FirstSteps(Lesson.WORD).touch(1).touch(0))
        assertEquals(Lesson.WORD.things, FirstSteps.WORDS.size)
    }
}
