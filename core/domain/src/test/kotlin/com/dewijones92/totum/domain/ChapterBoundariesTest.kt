package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class ChapterBoundariesTest {

    private val chapters = listOf(
        Chapter(0.minutes, "Intro"),
        Chapter(10.minutes, "The long middle"),
        Chapter(40.minutes, "Questions"),
    )
    private val lengthMs = 60 * 60_000L

    @Test
    fun `a chapter ends where the next one starts`() {
        val end = ChapterBoundaries.endOfChapterAt(chapters, 12 * 60_000L, lengthMs)!!
        assertEquals("The long middle", end.title)
        assertEquals(40 * 60_000L, end.boundaryMs)
        assertEquals(false, end.last)
    }

    @Test
    fun `the last chapter ends with the item`() {
        val end = ChapterBoundaries.endOfChapterAt(chapters, 50 * 60_000L, lengthMs)!!
        assertEquals("Questions", end.title)
        assertEquals(lengthMs, end.boundaryMs)
        assertEquals(true, end.last)
    }

    @Test
    fun `the last chapter of an item of unknown length has no boundary to stop at`() {
        assertNull(ChapterBoundaries.endOfChapterAt(chapters, 50 * 60_000L, null)!!.boundaryMs)
    }

    @Test
    fun `no chapters means nothing to offer`() {
        assertNull(ChapterBoundaries.endOfChapterAt(emptyList(), 1_000L, lengthMs))
    }

    @Test
    fun `before the first chapter the lead-in ends at the first chapter`() {
        val late = listOf(Chapter(1.minutes, "Start"), Chapter(5.minutes, "Next"))
        val end = ChapterBoundaries.endOfChapterAt(late, 10_000L, lengthMs)!!
        assertEquals("", end.title)
        assertEquals(60_000L, end.boundaryMs)
    }

    @Test
    fun `unsorted chapters are read in order`() {
        val end = ChapterBoundaries.endOfChapterAt(chapters.reversed(), 12 * 60_000L, lengthMs)!!
        assertEquals(40 * 60_000L, end.boundaryMs)
    }

    @Test
    fun `playing up to the boundary waits, reaching it fires`() {
        val armed = ChapterBoundaries.endOfChapterAt(chapters, 12 * 60_000L, lengthMs)!!
        assertEquals(
            ChapterStopVerdict.Wait(armed),
            ChapterBoundaries.judge(armed, chapters, 39 * 60_000L, lengthMs, slackMs = 2_000),
        )
        assertEquals(
            ChapterStopVerdict.Fire,
            ChapterBoundaries.judge(armed, chapters, 40 * 60_000L + 500, lengthMs, slackMs = 2_000),
        )
    }

    @Test
    fun `a seek past the boundary retargets to the chapter it landed in, and does not fire`() {
        val armed = ChapterBoundaries.endOfChapterAt(chapters, 12 * 60_000L, lengthMs)!!
        val verdict = ChapterBoundaries.judge(armed, chapters, 45 * 60_000L, lengthMs, slackMs = 2_000)
        assertEquals(
            ChapterStopVerdict.Retarget(ChapterBoundaries.endOfChapterAt(chapters, 45 * 60_000L, lengthMs)!!),
            verdict,
        )
    }

    @Test
    fun `a seek back before the chapter retargets to the chapter it landed in`() {
        val armed = ChapterBoundaries.endOfChapterAt(chapters, 12 * 60_000L, lengthMs)!!
        val verdict = ChapterBoundaries.judge(armed, chapters, 2 * 60_000L, lengthMs, slackMs = 2_000)
        assertEquals("Intro", (verdict as ChapterStopVerdict.Retarget).end.title)
    }
}
