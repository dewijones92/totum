package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class MusicMeadowTest {
    @Test
    fun `any key may be touched, and only the one that is asked for goes on with the song`() {
        val song = MusicMeadow.song(Step.FIRST, ride = 0)
        val asked = checkNotNull(song.asked)
        assertEquals(song, song.play(asked + 1))
        assertEquals(1, song.play(asked).played)
        assertTrue(song.notes.fold(song, Song::play).done)
    }

    @Test
    fun `songs grow with the child, stay on the keys and change with the round`() {
        val long = Step.entries.map { MusicMeadow.song(it, ride = 0).notes.size }
        assertEquals(listOf(3, 4, 5, 6, 7, 8), long)
        val songs = (0..5).map { MusicMeadow.song(Step.SIXTH, it).notes }
        assertEquals(6, songs.toSet().size)
        assertTrue(songs.flatten().all { it in 0 until Instrument.PIANO.notes })
    }

    @Test
    fun `a strum is over when every string was crossed, in any order and with any number of fingers`() {
        val begun = MusicMeadow.strums(Step.FIRST)
        val once = listOf(2, 0, 0, 1, 3).fold(begun, Strumming::cross)
        assertEquals(1, once.done)
        assertEquals(emptySet<Int>(), once.crossed)
        assertEquals("there is no such string", begun, begun.cross(9))
        val all = generateSequence(0) { (it + 1) % begun.strings }.take(begun.strums * begun.strings)
            .fold(begun, Strumming::cross)
        assertTrue(all.over)
        assertEquals(all, all.cross(0))
    }

    @Test
    fun `the drum is answered beat by beat, and after a slip the same pattern comes again`() {
        val echo = Echo(listOf(listOf(0), listOf(1, 0)))
        val next = echo.beat(0)
        assertEquals(1, next.nth)
        val slipped = next.beat(1).beat(1)
        assertEquals(next.copy(slips = 1), slipped)
        assertTrue(slipped.beat(1).beat(0).done)
        assertNull(slipped.beat(1).beat(0).asked)
    }

    @Test
    fun `whoever asks to hear the pattern again begins it again, and that is no slip`() {
        val halfway = Echo(listOf(listOf(1, 0), listOf(0, 0, 1)), slips = 1).beat(1)
        val again = halfway.again()
        assertEquals(1, again.asked)
        assertEquals(halfway.slips, again.slips)
        val next = again.beat(1).beat(0)
        assertEquals(1, next.nth)
        assertEquals(1, next.slips)
        assertEquals("what is done stays done", next, next.again())
    }

    @Test
    fun `the first pattern is one beat, and they grow`() {
        val first = MusicMeadow.echo(Step.FIRST, Random(1))
        assertEquals(listOf(1, 2, 3), first.patterns.map(List<Int>::size))
        assertEquals(listOf(2, 3, 4), MusicMeadow.echo(Step.FOURTH, Random(1)).patterns.map(List<Int>::size))
    }

    @Test
    fun `the sound that is asked for is always among the instruments`() {
        Step.entries.forEach { step ->
            val same = MusicMeadow.sameSounds(step, Random(step.ordinal))
            assertEquals(3, same.asks.map(Alike::sounds).toSet().size)
            same.asks.forEach {
                assertTrue(it.sounds in it.among)
                assertEquals(it.among.size, it.among.toSet().size)
            }
            val other = checkNotNull(same.asked).run { (among - sounds).first() }
            assertEquals("a wrong one changes nothing", same, same.choose(other))
            assertTrue(same.asks.fold(same) { now, ask -> now.choose(ask.sounds) }.done)
        }
    }

    @Test
    fun `every note is short, soft at the start and quieter than the words, and no two sound alike`() {
        Instrument.entries.forEach { instrument ->
            Words[instrument.word]
            val notes = List(instrument.notes, instrument::note)
            notes.forEach { sound ->
                assertTrue("$instrument", sound.size <= OwnTake.RATE)
                val begins = sound.take(OwnTake.RATE / 2_000)
                assertTrue("$instrument", begins.all { abs(it.toInt()) < Short.MAX_VALUE / 10 })
                val loud = Loudness.of(sound.map { it / 32_768.0 }.toDoubleArray())
                assertTrue("$instrument at $loud", loud < Loudness.OF_THE_CLIPS - 5.5)
            }
            assertNotEquals(notes.first().toList(), notes.last().toList())
        }
    }

    @Test
    fun `a melody of one's own is played back as long as it is`() {
        val short = Instrument.PIANO.song(listOf(0, 2), everyMs = 300)
        val long = Instrument.PIANO.song(listOf(0, 2, 4, 1), everyMs = 300)
        assertEquals(OwnTake.RATE * 600 / 1_000, long.size - short.size)
        assertFalse(short.all { it.toInt() == 0 })
    }
}
