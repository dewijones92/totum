package com.dewijones92.totum.tell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageBoardTest {
    private val notes = mutableListOf<String>()
    private val board = MessageBoard({ READING }, rest = { "${it.size} more of ${it.distinct()}" }) { notes += it }
    private val shell = MessagePlace()
    private val sheet = MessagePlace()

    private fun plain(words: String) = Message.Plain(words, "test")
    private fun failure(words: String) = Message.Failure(words, "test")
    private fun withUndo(words: String) = Message.Plain(words, "test", MessageButton("Undo") {})

    private fun inFront(place: MessagePlace = shell, now: Long = 0) {
        board.enter(place)
        board.focus(place, true, now)
    }

    private fun wordsAt(now: Long) = board.look(now).showing?.message?.words

    private fun wordsFrom(now: Long, forMs: Long): List<String> =
        generateSequence(now) { it + 100 }.takeWhile { it < now + forMs }.mapNotNull { wordsAt(it) }.toList().distinct()

    private fun toastsAt(now: Long) = board.look(now).toasts.map { it.words }

    @Test
    fun `the page in front shows a message for its reading time`() {
        inFront()
        board.tell(plain("done"), 0)

        val look = board.look(0)

        assertEquals("done", look.showing?.message?.words)
        assertSame(shell, look.showing?.place)
        assertTrue(look.toasts.isEmpty())
        assertEquals(READING, look.again)
        assertEquals("done", wordsAt(READING - 1))
        assertNull(wordsAt(READING))
    }

    @Test
    fun `what went well gives way after two seconds once something waits`() {
        inFront()
        board.tell(plain("one"), 0)
        board.look(0)
        board.tell(plain("two"), 500)

        val look = board.look(500)

        assertEquals("one", look.showing?.message?.words)
        assertEquals(1_500L, look.again)
        assertEquals("one", wordsAt(1_999))
        assertEquals("two", wordsAt(2_000))
    }

    @Test
    fun `a message told late gives way at once to one that comes after its two seconds`() {
        inFront()
        board.tell(plain("one"), 0)
        board.look(0)
        board.tell(plain("two"), 3_000)

        assertEquals("two", wordsAt(3_000))
    }

    @Test
    fun `a failure keeps its whole reading time, and what went well waits`() {
        inFront()
        board.tell(failure("could not"), 0)
        board.look(0)
        board.tell(plain("done"), 100)

        assertEquals("could not", wordsAt(READING - 1))
        assertEquals("done", wordsAt(READING))
    }

    @Test
    fun `of several that wait only the newest that went well is kept, and every failure`() {
        inFront()
        board.tell(failure("first"), 0)
        board.look(0)
        board.tell(plain("old news"), 100)
        board.tell(failure("second"), 200)
        board.tell(plain("news"), 300)
        board.tell(failure("third"), 400)

        assertEquals(listOf("first", "second", "news", "third"), wordsFrom(400, 6 * READING))
    }

    @Test
    fun `of two failures about the same thing that wait only the newer is told`() {
        inFront()
        board.tell(failure("on the bar"), 0)
        board.look(0)
        board.tell(Message.Failure("the TV refused one", "test", about = "the TV"), 100)
        board.tell(Message.Failure("the speaker refused it", "test", about = "the speaker"), 200)
        board.tell(Message.Failure("the TV refused two", "test", about = "the TV"), 300)

        val told = wordsFrom(300, forMs = 5 * READING)

        assertEquals(listOf("on the bar", "the speaker refused it", "the TV refused two"), told)
        assertTrue("$notes", notes.any { "a newer one is about the same" in it })
    }

    @Test
    fun `an Undo behind ten failures is next, and of the failures the newest and one line for the rest`() {
        inFront()
        (1..10).forEach { n ->
            board.tell(failure("failure $n"), n * 100L)
            board.look(n * 100L)
        }
        board.tell(withUndo("removed"), 2_000)

        assertEquals("the one being read keeps its time", "failure 1", wordsAt(100 + READING - 1))
        assertEquals("removed", wordsAt(100 + READING))
        assertEquals(listOf("removed", "failure 10", "8 more of [test]"), wordsFrom(100 + READING, 6 * READING))
    }

    @Test
    fun `three failures that wait are all told, and the fourth makes one line of the others`() {
        inFront()
        board.tell(failure("being read"), 0)
        board.look(0)
        listOf("a", "b", "c").forEach { board.tell(failure(it), 100) }
        assertEquals(listOf("being read", "a", "b", "c"), wordsFrom(100, 5 * READING))

        board.tell(failure("being read"), 6 * READING)
        board.look(6 * READING)
        listOf("a", "b", "c").forEach { board.tell(failure(it), 6 * READING) }
        board.tell(Message.Failure("d", "play"), 6 * READING)
        assertEquals(listOf("being read", "d", "3 more of [test]"), wordsFrom(6 * READING, 5 * READING))
    }

    @Test
    fun `a failure that comes while the line for the rest waits is told itself, and the line counts on`() {
        inFront()
        (1..5).forEach { board.tell(failure("failure $it"), 0) }
        assertEquals("failure 5", wordsAt(0))

        board.tell(failure("failure 6"), 1_000)
        board.tell(Message.Failure("failure 7", "play"), 1_100)

        assertEquals(listOf("failure 5", "failure 7", "5 more of [test]"), wordsFrom(1_100, 5 * READING))
    }

    @Test
    fun `a message with something to tap neither gives way nor is dropped`() {
        inFront()
        board.tell(withUndo("one removed"), 0)
        board.look(0)
        board.tell(withUndo("another removed"), 100)
        board.tell(plain("done"), 200)

        assertEquals("one removed", wordsAt(READING - 1))
        assertEquals("another removed", wordsAt(READING))
        assertEquals("done", wordsAt(2 * READING))
    }

    @Test
    fun `the same failure within a second is one failure, whatever its button`() {
        inFront()
        board.tell(Message.Failure("could not", "test", MessageButton("Listen") {}), 0)
        board.look(0)
        board.tell(Message.Failure("could not", "test", MessageButton("Listen") {}), 2)

        assertNull(wordsAt(READING))
        assertTrue(notes.any { "dropped" in it })
    }

    @Test
    fun `the same words after a second, and two Undos with the same words, are told again`() {
        inFront()
        board.tell(withUndo("removed"), 0)
        board.look(0)
        board.tell(withUndo("removed"), 2)
        assertEquals("removed", wordsAt(READING))
        board.look(2 * READING)

        board.tell(plain("done"), 3 * READING)
        board.look(3 * READING)
        board.tell(plain("done"), 3 * READING + MessageBoard.SAME_WORDS_WITHIN_MS)

        assertEquals("done", wordsAt(3 * READING + MessageBoard.GIVES_WAY_AFTER_MS))
        assertEquals("done", wordsAt(4 * READING + 1))
    }

    @Test
    fun `with no page at all it is a toast at once`() {
        board.tell(plain("done"), 0)

        val look = board.look(0)

        assertEquals(listOf("done"), look.toasts.map { it.words })
        assertNull(look.showing)
        assertNull(look.again)
        assertTrue(notes.single().startsWith("a toast, no page to show it"))
    }

    @Test
    fun `a page that is only being made again gets the message, not a toast`() {
        inFront()
        board.leave(shell, 1_000)
        board.tell(plain("done"), 1_100)
        assertTrue(toastsAt(1_100).isEmpty())

        inFront(now = 1_300)

        assertEquals("done", wordsAt(1_300))
    }

    @Test
    fun `picked in a menu, it waits for the menu to close and is shown on the page`() {
        inFront()
        board.focus(shell, false, 1_000)
        board.tell(plain("done"), 2_000)

        val look = board.look(2_000)
        assertNull(look.showing)
        assertTrue(look.toasts.isEmpty())
        assertEquals(MessageBoard.FOCUS_WITHIN_MS, look.again)

        board.focus(shell, true, 2_180)
        assertEquals("done", wordsAt(2_180))
    }

    @Test
    fun `under a sheet that stays open it is a toast, said in the log without its words`() {
        inFront()
        board.focus(shell, false, 1_000)
        board.tell(plain("a private title"), 5_000)
        assertTrue(toastsAt(5_599).isEmpty())

        assertEquals(listOf("a private title"), toastsAt(5_600))
        assertNull(board.look(5_600).again)
        board.focus(shell, true, 9_000)

        assertNull("the toast alone is enough for what went well", wordsAt(9_000))
        assertTrue(notes.any { "no focus after 600ms" in it && "plain [test, 15 characters]" in it })
        assertFalse(notes.any { "private" in it })
    }

    @Test
    fun `a failure too long for a toast is told as one and comes on the bar once the sheet is closed`() {
        inFront()
        board.focus(shell, false, 1_000)
        val short = "x".repeat(A_TOAST_SHOWS)
        val long = "y".repeat(A_TOAST_SHOWS + 1)
        board.tell(failure(short), 2_000)
        board.tell(failure(long), 2_000)
        assertEquals(listOf(short, long), toastsAt(2_600))

        board.focus(shell, true, 30_000)

        assertEquals(long, wordsAt(30_000))
        assertNull(wordsAt(30_000 + READING))
    }

    @Test
    fun `an Undo that could only be a toast is still offered once the sheet is closed`() {
        inFront()
        board.focus(shell, false, 1_000)
        board.tell(withUndo("removed"), 2_000)
        assertEquals(listOf("removed"), toastsAt(2_600))

        board.focus(shell, true, 4_000)

        assertEquals("removed", wordsAt(4_000))
    }

    @Test
    fun `kept for the bar, a failure is dropped after two minutes and an Undo after ten`() {
        val long = "y".repeat(A_TOAST_SHOWS + 1)
        board.tell(failure(long), 0)
        board.tell(withUndo("removed"), 0)
        board.look(0)
        board.look(WaitingLine.A_FAILURE_KEPT_FOR_MS + 1)
        inFront(now = WaitingLine.AN_OFFER_KEPT_FOR_MS)
        assertEquals(listOf("removed"), wordsFrom(WaitingLine.AN_OFFER_KEPT_FOR_MS, 3 * READING))
        assertTrue(notes.any { it.startsWith("too old to tell") && "failure" in it })

        val later = 2 * WaitingLine.AN_OFFER_KEPT_FOR_MS
        board.leave(shell, later)
        board.tell(failure(long), later + 1_000)
        board.tell(withUndo("removed"), later + 1_000)
        board.look(later + 1_000)
        inFront(now = later + 1_001 + WaitingLine.AN_OFFER_KEPT_FOR_MS)
        assertNull(wordsAt(later + 1_001 + WaitingLine.AN_OFFER_KEPT_FOR_MS))
    }

    @Test
    fun `within its two minutes a kept failure is told, after an Undo that is also kept`() {
        val long = "y".repeat(A_TOAST_SHOWS + 1)
        board.tell(failure(long), 0)
        board.tell(withUndo("removed"), 0)
        assertEquals(listOf(long, "removed"), toastsAt(0))

        val back = WaitingLine.A_FAILURE_KEPT_FOR_MS - READING
        inFront(now = back)

        assertEquals(listOf("removed", long), wordsFrom(back, 3 * READING))
    }

    @Test
    fun `a failure covered before it was read comes back with its whole reading time`() {
        inFront()
        board.tell(failure("could not"), 0)
        board.look(0)
        board.focus(shell, false, 1_000)
        assertEquals("could not", wordsAt(1_599))
        assertNull(wordsAt(1_600))
        assertTrue("it was a bar, not a toast", toastsAt(1_601).isEmpty())

        board.focus(shell, true, 8_000)

        assertEquals("could not", wordsAt(8_000))
        assertEquals("could not", wordsAt(8_000 + READING - 1))
        assertNull(wordsAt(8_000 + READING))
    }

    @Test
    fun `told just as a sheet opens it is a toast, and a long failure is also on the bar afterwards`() {
        inFront()
        val long = "y".repeat(A_TOAST_SHOWS + 1)
        board.tell(failure(long), 1_000)
        assertEquals(long, wordsAt(1_000))
        board.focus(shell, false, 1_016)
        assertEquals(600L, board.look(1_016).again)
        assertTrue(toastsAt(1_615).isEmpty())

        assertEquals(listOf(long), toastsAt(1_616))
        assertNull(wordsAt(1_617))
        board.focus(shell, true, 30_000)
        assertEquals(long, wordsAt(30_000))
    }

    @Test
    fun `told just as its page closes for good it is a toast, and only the newest that went well`() {
        inFront()
        board.tell(plain("saved"), 1_000)
        board.look(1_000)
        board.leave(shell, 1_100)
        assertTrue(toastsAt(1_699).isEmpty())
        assertEquals(listOf("saved"), toastsAt(1_700))

        inFront(now = 5_000)
        board.tell(plain("one"), 5_000)
        board.look(5_000)
        board.focus(shell, false, 5_010)
        board.tell(plain("two"), 5_020)
        assertEquals(listOf("two"), listOf(5_610L, 5_620L).flatMap(::toastsAt))
    }

    @Test
    fun `an Undo that something covers comes back once with its whole time`() {
        inFront()
        board.tell(withUndo("removed"), 0)
        board.look(0)
        board.focus(shell, false, 1_000)
        assertEquals("removed", wordsAt(1_599))
        assertNull(wordsAt(1_600))
        assertTrue("it was a bar, not a toast", toastsAt(1_601).isEmpty())

        board.focus(shell, true, 8_000)
        assertEquals("removed", wordsAt(8_000))
        board.focus(shell, false, 9_000)

        assertEquals("the second time it runs out where it is", "removed", wordsAt(8_000 + READING - 1))
        assertNull(wordsAt(8_000 + READING))
        board.focus(shell, true, 20_000)
        assertNull(wordsAt(20_000))
    }

    @Test
    fun `it moves to the sheet that opens over the page, and back`() {
        inFront()
        board.tell(withUndo("removed"), 0)
        val first = board.look(0).showing!!

        board.focus(shell, false, 100)
        inFront(sheet, now = 150)
        assertSame(sheet, board.look(150).showing?.place)
        assertEquals("the same message, so its time runs on", first.id, board.look(150).showing?.id)

        board.leave(sheet, 300)
        board.focus(shell, true, 350)
        assertSame(shell, board.look(350).showing?.place)
        assertNull(wordsAt(READING))
    }

    @Test
    fun `put away by hand it is gone, and the next one comes`() {
        inFront()
        board.tell(failure("one"), 0)
        val one = board.look(0).showing!!
        board.tell(failure("two"), 100)

        assertTrue(board.end(one.id, "put away"))
        assertEquals("two", wordsAt(200))
        assertFalse("a late second swipe must not take the next one with it", board.end(one.id, "put away"))
        assertEquals("two", wordsAt(300))
    }

    @Test
    fun `what is taken back goes from the bar and from the line, with a note why, and the others stay`() {
        inFront()
        board.tell(withUndo("gone, on the bar"), 0)
        board.look(0)
        board.tell(withUndo("stays"), 1)
        board.tell(withUndo("gone, waiting"), 2)

        board.takeBack("its group was deleted") { it.words.startsWith("gone") }

        assertEquals(listOf("stays"), wordsFrom(3, 2 * READING))
        assertEquals(2, notes.count { "taken back" in it && "its group was deleted" in it })
    }

    @Test
    fun `an offer that is taken back while it is covered does not come back`() {
        inFront()
        board.tell(withUndo("removed"), 0)
        board.look(0)
        board.focus(shell, false, 1_000)
        board.look(1_700)

        board.takeBack("its group was deleted") { it.words == "removed" }
        board.focus(shell, true, 2_000)

        assertNull(wordsAt(2_000))
    }

    @Test
    fun `forgotten, nothing is shown and nothing waits`() {
        inFront()
        board.tell(failure("one"), 0)
        board.tell(failure("two"), 0)
        board.look(0)

        board.takeBack("forgotten") { true }

        assertNull(wordsAt(1))
        assertNull(board.look(1).again)
        board.tell(failure("two"), 2)
        assertEquals("two", wordsAt(2))
    }

    @Test
    fun `reading takes four to ten seconds, and a button asks for its own`() {
        assertEquals(4_000L, readingTimeMs(plain("short")))
        assertEquals(1_500L + 100 * 60, readingTimeMs(plain("x".repeat(100))))
        assertEquals(10_000L, readingTimeMs(plain("x".repeat(400))))
        assertEquals(10_000L, readingTimeMs(Message.Plain("short", "test", MessageButton("Undo", 10_000) {})))
    }

    private companion object {
        const val READING = 5_000L
    }
}
