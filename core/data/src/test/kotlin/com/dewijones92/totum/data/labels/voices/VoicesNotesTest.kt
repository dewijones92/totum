package com.dewijones92.totum.data.labels.voices

import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.labels.NotebookFile
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.days

class VoicesNotesTest {
    private class AFile : NotebookFile<VoicesNotebook> {
        var reads = 0
        var readBy: Thread? = null
        var holds = VoicesNotebook(
            notes = mapOf("made-up-old" to VoicesNote(VoicesOutcome.SEVERAL, VoicesQuestion.VERSION, at = 0)),
            day = 20_000,
            pieces = 7,
        )

        override fun load(): VoicesNotebook = holds.also {
            reads++
            readBy = Thread.currentThread()
        }

        override fun save(book: VoicesNotebook) {
            holds = book
        }
    }

    private val file = AFile()
    private var clock = 20_000.days.inWholeMilliseconds
    private val now = { clock }

    @Test
    fun `a note written before anything was read stands beside those in the file`() = runTest {
        val notes = VoicesNotes(file, now)
        notes.note(MediaItemId("made-up-new"), VoicesOutcome.TOO_SHORT)
        notes.countPiece()

        assertEquals(setOf("made-up-old", "made-up-new"), file.holds.notes.keys)
        assertEquals(8, file.holds.pieces)
        assertEquals(1, file.reads)
    }

    @Test
    fun `what was asked before is known to the first question, and the file is read once`() = runTest {
        val notes = VoicesNotes(file, now)
        assertFalse(notes.isDue(MediaItemId("made-up-old")))
        assertTrue(notes.isDue(MediaItemId("made-up-new")))
        assertEquals(7, notes.today().pieces)
        assertEquals(1, file.reads)
    }

    @Test
    fun `a refusal is in the file at once and holds for a day, also when the clock is set back`() = runTest {
        val notes = VoicesNotes(file, now)
        assertFalse(notes.restsFromYouTube())
        notes.refused(clock)
        assertEquals(clock, file.holds.refusedAt)
        assertTrue(VoicesNotes(file, now).restsFromYouTube())

        clock -= 300.days.inWholeMilliseconds
        assertTrue(notes.restsFromYouTube())
        clock += 1.days.inWholeMilliseconds
        assertFalse("a day from when it was seen that the clock went back", notes.restsFromYouTube())
    }

    @Test
    fun `looking at the notes reads no file, and reading happens beside the caller`() = runTest {
        val notes = VoicesNotes(file, now)
        assertEquals(emptyMap<String, VoicesNote>(), notes.book.value.notes)
        assertNull(notes.ifRead())
        assertEquals(0, file.reads)

        val caller = Thread.currentThread()
        notes.read()
        assertNotEquals(caller, file.readBy)
        assertEquals(setOf("made-up-old"), notes.book.value.notes.keys)
        assertEquals(7, notes.ifRead()?.pieces)
    }

    @Test
    fun `saved notes from before ONE still decode and ONE counts as answered`() = runTest {
        val legacyJson = """
            {"notes":{"old-several":{"outcome":"SEVERAL","version":1,"at":10},
            "old-unsure":{"outcome":"NOT_SAID","version":1,"at":20}},"day":20000,"answered":2}
        """.trimIndent()
        val decoded = AskJson.decodeFromString(VoicesNotebook.serializer(), legacyJson)
        assertEquals(VoicesOutcome.SEVERAL, decoded.notes["old-several"]?.outcome)
        assertEquals(VoicesOutcome.NOT_SAID, decoded.notes["old-unsure"]?.outcome)

        file.holds = decoded
        val notes = VoicesNotes(file, now)
        notes.note(MediaItemId("solo"), VoicesOutcome.ONE)
        assertEquals(3, file.holds.answered)
        assertFalse(notes.isDue(MediaItemId("solo")))
        assertFalse(notes.isDue(MediaItemId("old-unsure")))
    }
}
