package com.dewijones92.totum.tell

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TellerTest {
    private val toasted = mutableListOf<String>()
    private val page = MessagePlace()

    private fun TestScope.teller() = Teller(this, { toasted += it }, nowMs = { testScheduler.currentTime })

    private fun Teller.inFront() {
        enter(page)
        focus(page, true)
    }

    private fun Teller.words() = showing.value?.message?.words

    @Test
    fun `it is on the bar as soon as it is told and goes by itself`() = runTest {
        val teller = teller()
        teller.inFront()

        teller.wentWell("done", "test")
        assertEquals("done", teller.words())

        advanceTimeBy(3_999)
        assertEquals("done", teller.words())
        advanceTimeBy(2)
        assertNull(teller.words())
        assertTrue(toasted.isEmpty())
    }

    @Test
    fun `with no page in front it is a toast`() = runTest {
        teller().failed("could not", "test")
        runCurrent()

        assertEquals(listOf("could not"), toasted)
    }

    @Test
    fun `nobody has to ask again for the toast of a message whose sheet stays open`() = runTest {
        val teller = teller()
        teller.enter(page)

        teller.wentWell("done", "test")
        advanceTimeBy(599)
        assertTrue(toasted.isEmpty())
        advanceTimeBy(2)

        assertEquals(listOf("done"), toasted)
    }

    @Test
    fun `its button runs once and the next message comes`() = runTest {
        val teller = teller()
        teller.inFront()
        var undone = 0
        teller.tell(Message.Plain("removed", "test", MessageButton("Undo") { undone++ }))
        teller.failed("could not", "test")
        val removed = teller.showing.value!!

        teller.buttonTapped(removed)
        teller.buttonTapped(removed)

        assertEquals(1, undone)
        assertEquals("could not", teller.words())
    }

    @Test
    fun `what a button does may tell something itself`() = runTest {
        val teller = teller()
        teller.inFront()
        teller.tell(Message.Plain("removed", "test", MessageButton("Undo") { teller.failed("too late", "test") }))

        teller.buttonTapped(teller.showing.value!!)

        assertEquals("too late", teller.words())
    }

    @Test
    fun `put away after its time was up it takes nothing with it`() = runTest {
        val teller = teller()
        teller.inFront()
        teller.failed("one", "test")
        teller.failed("two", "test")
        val one = teller.showing.value!!
        advanceTimeBy(4_001)

        teller.putAway(one)

        assertEquals("two", teller.words())
    }

    @Test
    fun `withdrawn are the offers about one thing, and neither those about another nor what failed`() = runTest {
        val teller = teller()
        teller.inFront()
        fun offer(words: String, about: String) =
            teller.tell(Message.Plain(words, "group", MessageButton("Undo") {}, about))
        offer("one from A", "group a")
        offer("two from A", "group a")
        offer("one from B", "group b")
        teller.tell(Message.Failure("could not", "group", about = "group a"))

        teller.withdraw("group a", "its group was deleted")

        assertEquals("one from B", teller.words())
        advanceTimeBy(4_001)
        assertEquals("could not", teller.words())
    }
}
