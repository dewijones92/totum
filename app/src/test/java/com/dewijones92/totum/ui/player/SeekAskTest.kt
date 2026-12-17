package com.dewijones92.totum.ui.player

import com.dewijones92.totum.common.Diag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekAskTest {

    private val nearTheStart = SeekBarTouch(
        fromMs = 1_099_119,
        firstMs = 49_441,
        toMs = 49_441,
        changes = 1,
        heldMs = 90,
        lengthMs = 2_400_000,
    )

    private val underTheArtwork =
        SeekBarPlace(onVideo = false, controlsShown = true, fullScreen = false, landscape = false)

    @Test
    fun `the line says which control asked, from where to where and how far`() {
        val ask = SeekAsk(SeekSource.SEEK_BAR, 49_441, "a tap on the seek bar")

        assertEquals(
            "dewidebug the seek bar asked for a seek from 1099119ms to 49441ms (-1049678ms): a tap on the seek bar",
            seekAskLine(ask, fromMs = 1_099_119),
        )
        assertEquals(
            "dewidebug the chapter list asked for a seek from 10000ms to 754000ms (+744000ms)",
            seekAskLine(SeekAsk(SeekSource.CHAPTER_LIST, 754_000), fromMs = 10_000),
        )
    }

    @Test
    fun `a place the screen could not read is said so, not left out`() {
        assertEquals(
            "dewidebug a transcript line asked for a seek from a place the screen could not read to 61000ms: " +
                "line tapped, 3 of 40",
            seekAskLine(SeekAsk(SeekSource.TRANSCRIPT_LINE, 61_000, "line tapped, 3 of 40"), fromMs = null),
        )
    }

    @Test
    fun `every source names itself in words, never a class or enum name`() {
        val words = SeekSource.entries.map { seekAskLine(SeekAsk(it, 0), 0) }

        assertEquals(SeekSource.entries.size, words.toSet().size)
        SeekSource.entries.forEach { source ->
            assertTrue(words.none { it.contains(source.name) })
        }
    }

    @Test
    fun `asking seeks to the place asked and logs it once under the seek tag`() {
        val said = mutableListOf<Pair<String, String>>()
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> said += tag to message }
        val seeks = mutableListOf<Long>()
        try {
            askSeek(SeekAsk(SeekSource.TIME_LINK, 83_000, "a time in the description tapped"), 5_000) { seeks += it }
        } finally {
            Diag.sink = before
        }

        assertEquals(listOf(83_000L), seeks)
        assertEquals(1, said.size)
        assertEquals("seek", said.single().first)
        assertTrue(said.single().second, said.single().second.startsWith("dewidebug a time link in the description"))
    }

    @Test
    fun `one change that does not move is a tap, wherever it lands`() {
        assertEquals(SeekGesture.TAP, seekGesture(nearTheStart))
        assertEquals(SeekGesture.TAP, seekGesture(nearTheStart.copy(changes = 3, toMs = 49_441 + 20_000)))
    }

    @Test
    fun `moving the thumb more than a hundredth of the length, or many changes, is a drag`() {
        assertEquals(SeekGesture.DRAG, seekGesture(nearTheStart.copy(changes = 2, toMs = 49_441 + 24_001)))
        assertEquals(SeekGesture.DRAG, seekGesture(nearTheStart.copy(changes = 4)))
        assertEquals(
            SeekGesture.DRAG,
            seekGesture(nearTheStart.copy(firstMs = 1_099_119, toMs = 49_441, changes = 30, heldMs = 1_400)),
        )
    }

    @Test
    fun `the seek bar's detail carries the gesture, the first touch, the movement and where the bar was`() {
        val detail = seekBarDetail(
            nearTheStart,
            SeekBarPlace(onVideo = true, controlsShown = false, fullScreen = true, landscape = true),
        )

        assertEquals(
            "a tap on the seek bar over the video; the first touch landed at 49441ms (-1049678ms from the thumb " +
                "at 1099119ms), then moved 0ms in 1 change(s) over 90ms [length=2400000ms controlsShown=false " +
                "fullScreen=true landscape=true]",
            detail,
        )
        assertTrue(seekBarDetail(nearTheStart, underTheArtwork).contains("under the artwork"))
    }
}
