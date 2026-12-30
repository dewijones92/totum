package com.dewijones92.totum.targets.wake

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WakeGateTest {

    private val scope = TestScope(UnconfinedTestDispatcher())
    private var atHome: suspend () -> Boolean? = { false }
    private val gate = WakeGate({ atHome() }, nowMs = { scope.testScheduler.currentTime })

    private fun somebodyLooks() = scope.backgroundScope.launch { gate.question.collect {} }

    private fun asks(id: String = "tv", reason: WakeReason = WakeReason.Picked): Deferred<WakeVerdict> =
        scope.backgroundScope.async { gate.mayWake(id, "The $id", reason) }

    private fun answer(answer: WakeAnswer) = gate.answer(checkNotNull(gate.question.value), answer)

    @Test
    fun `each answer is its own verdict, and the question goes away`() = scope.runTest {
        somebodyLooks()
        mapOf(
            WakeAnswer.CANCEL to WakeVerdict.Cancelled,
            WakeAnswer.ONLY_OPEN to WakeVerdict.OnlyOpen,
            WakeAnswer.WAKE to WakeVerdict.Wake(fromAway = true),
        ).forEach { (answer, verdict) ->
            val asked = asks()
            answer(answer)

            assertEquals(verdict, asked.await())
            assertNull(gate.question.value)
        }
    }

    @Test
    fun `at home it is woken with no question, and that is known as not from away`() = scope.runTest {
        atHome = { true }

        assertEquals(WakeVerdict.Wake(fromAway = false), asks().await())
        assertNull(gate.question.value)
    }

    @Test
    fun `finding out where the phone is holds nothing up, and the question comes when it is known`() = scope.runTest {
        somebodyLooks()
        val found = CompletableDeferred<Boolean?>()
        atHome = { found.await() }

        val asked = asks()
        assertFalse("the tap has returned", asked.isCompleted)
        assertNull(gate.question.value)
        found.complete(null)

        assertNull("it cannot tell, and says so", checkNotNull(gate.question.value).atHome)
    }

    @Test
    fun `one yes counts for a minute and for that device only`() = scope.runTest {
        somebodyLooks()
        asks()
        answer(WakeAnswer.WAKE)

        assertEquals(WakeVerdict.Wake(fromAway = true), asks().await())
        val other = asks("other")
        assertNotNull("another device is another question", gate.question.value)
        answer(WakeAnswer.CANCEL)
        assertEquals(WakeVerdict.Cancelled, other.await())

        advanceTimeBy(WakeGate.ONE_YES_COUNTS_FOR_MS + 1)
        asks()
        assertNotNull("asked again after a minute", gate.question.value)
    }

    @Test
    fun `after a switch off the next start asks again, also within the minute`() = scope.runTest {
        somebodyLooks()
        asks()
        answer(WakeAnswer.WAKE)
        gate.forget("tv")

        asks()

        assertNotNull(gate.question.value)
    }

    @Test
    fun `a newer question takes the place of an older one, which wakes nothing`() = scope.runTest {
        somebodyLooks()
        val older = asks("old")
        val newer = asks("new", WakeReason.Plays("A talk"))

        assertEquals(WakeVerdict.NotAsked, older.await())
        assertEquals("The new", gate.question.value?.device)
        answer(WakeAnswer.WAKE)
        assertEquals(WakeVerdict.Wake(fromAway = true), newer.await())
    }

    @Test
    fun `an answer to a question that was replaced does not answer the newer one`() = scope.runTest {
        somebodyLooks()
        asks("old")
        val old = checkNotNull(gate.question.value)
        val newer = asks("new")

        gate.answer(old, WakeAnswer.WAKE)

        assertFalse(newer.isCompleted)
        assertEquals("The new", gate.question.value?.device)
    }

    @Test
    fun `a question nobody answers goes away by itself and wakes nothing`() = scope.runTest {
        somebodyLooks()
        val asked = asks()

        advanceTimeBy(WakeGate.ASKED_FOR_AT_MOST_MS + 1)

        assertEquals(WakeVerdict.NotAsked, asked.await())
        assertNull(gate.question.value)
    }

    @Test
    fun `a page that opens a moment later still asks`() = scope.runTest {
        asks()
        advanceTimeBy(1_000)
        assertNull(gate.question.value)

        somebodyLooks()

        assertNotNull(gate.question.value)
    }
}
