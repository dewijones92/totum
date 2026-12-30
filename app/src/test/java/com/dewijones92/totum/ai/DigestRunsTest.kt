package com.dewijones92.totum.ai

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.digest.DigestSubject
import com.dewijones92.totum.data.digest.TranscriptAnswer
import com.dewijones92.totum.data.digest.TranscriptDigest
import com.dewijones92.totum.data.digest.TranscriptReply
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalCoroutinesApi::class)
class DigestRunsTest {

    private val talk = DigestSubject("talk", "A talk", "Someone", 1200)
    private val other = DigestSubject("other", "Another", "Someone", 1200)
    private val operations = Operations()
    private var summary = CompletableDeferred<AskOutcome<TranscriptDigest>>()
    private val answers = mutableMapOf<String, CompletableDeferred<AskOutcome<TranscriptReply>>>()
    private var summariesAsked = 0

    private fun TestScope.runs() = DigestRuns(
        kept = MutableStateFlow(emptyMap()),
        summarise = { _, _, _ ->
            summariesAsked++
            summary.await()
        },
        ask = { _, _, question -> answers.getOrPut(question) { CompletableDeferred() }.await() },
        operations = operations,
        scope = backgroundScope,
    )

    private fun DigestRuns.answersFor(subject: DigestSubject) = asked.value[subject.itemId].orEmpty().map { it.answer }

    @Test
    fun `a summary says it is working, and a second press meanwhile asks nothing more`() = runTest {
        val runs = runs()

        runs.startSummary(talk, emptyList(), "Summarising", again = true)
        runs.startSummary(talk, emptyList(), "Summarising", again = true)
        testScheduler.runCurrent()

        assertEquals(DigestRuns.Summary.Working, runs.summaries.value["talk"])
        assertEquals(1, summariesAsked)
        summary.complete(AskOutcome.Answered(TranscriptDigest(listOf("One."), emptyList()), 1))
        testScheduler.runCurrent()
        assertEquals(null, runs.summaries.value["talk"])
    }

    @Test
    fun `summarising again says why it failed`() = runTest {
        val runs = runs()
        runs.startSummary(talk, emptyList(), "Summarising", again = true)

        summary.complete(AskOutcome.Failed("❌ The home server is busy"))
        testScheduler.runCurrent()

        assertEquals(DigestRuns.Summary.Failed("❌ The home server is busy"), runs.summaries.value["talk"])
    }

    @Test
    fun `the page says why it failed, and the log does not, because it can quote the transcript`() = runTest {
        val before = Diag.sink
        val logged = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
        val runs = runs()
        try {
            runs.startSummary(talk, emptyList(), "Summarising", again = true)
            summary.complete(AskOutcome.Failed("❌ no structured answer: the lamp keeper said"))
            testScheduler.runCurrent()
        } finally {
            Diag.sink = before
        }
        val said = DigestRuns.Summary.Failed("❌ no structured answer: the lamp keeper said")
        assertEquals(said, runs.summaries.value["talk"])
        assertTrue(logged.toString(), logged.any { "Failed(why=44 characters)" in it })
        assertTrue(logged.toString(), logged.none { "lamp keeper" in it })
    }

    @Test
    fun `a summary stopped from the progress strip can be asked for again`() = runTest {
        val runs = runs()
        runs.startSummary(talk, emptyList(), "Summarising", again = false)
        testScheduler.runCurrent()

        operations.cancel(operations.running.value.single().id)
        testScheduler.runCurrent()

        assertEquals(null, runs.summaries.value["talk"])
    }

    @Test
    fun `each question gets its own answer, whichever comes first, and items do not mix`() = runTest {
        val runs = runs()
        runs.startAsking(talk, emptyList(), "first?", "Asking")
        runs.startAsking(talk, emptyList(), "second?", "Asking")
        runs.startAsking(other, emptyList(), "elsewhere?", "Asking")
        testScheduler.runCurrent()
        val given = TranscriptAnswer(found = true, answer = "Yes", moments = emptyList())

        answers.getValue("second?").complete(AskOutcome.Answered(TranscriptReply(given, shortened = true), 1))
        answers.getValue("first?").complete(AskOutcome.Failed("❌ No answer"))
        testScheduler.runCurrent()

        assertEquals(
            listOf(DigestRuns.Answer.Failed("❌ No answer"), DigestRuns.Answer.Given(given, shortened = true)),
            runs.answersFor(talk),
        )
        assertEquals(listOf(DigestRuns.Answer.Working), runs.answersFor(other))
    }

    @Test
    fun `a question stopped from the progress strip says so`() = runTest {
        val runs = runs()
        runs.startAsking(talk, emptyList(), "first?", "Asking")
        testScheduler.runCurrent()

        operations.cancel(operations.running.value.single().id)
        testScheduler.runCurrent()

        assertEquals(listOf(DigestRuns.Answer.Stopped), runs.answersFor(talk))
    }

    @Test
    fun `what is remembered has a limit, and the newest stay`() = runTest {
        val runs = runs()
        repeat(25) { runs.startAsking(talk, emptyList(), "q$it?", "Asking") }
        repeat(25) { runs.startAsking(DigestSubject("i$it", "", "", 1), emptyList(), "q?", "Asking") }
        testScheduler.runCurrent()

        assertEquals(20, runs.asked.value.size)
        assertTrue("i24" in runs.asked.value)
        assertTrue("talk" !in runs.asked.value)
    }
}
