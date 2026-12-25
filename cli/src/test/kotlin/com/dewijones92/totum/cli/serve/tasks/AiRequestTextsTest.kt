package com.dewijones92.totum.cli.serve.tasks

import com.dewijones92.totum.data.digest.TranscriptAskRequest
import com.dewijones92.totum.data.digest.TranscriptText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AiRequestTextsTest {

    private val folder = File("build/reports/tests/ai-requests")

    private fun write(case: String, prompt: AiPrompt) {
        val at = File(folder, "${prompt.what}/$case").apply { mkdirs() }
        File(at, "system.txt").writeText(prompt.system)
        File(at, "message.txt").writeText(prompt.message)
        File(at, "schema.json").writeText(prompt.schema)
    }

    @Test
    fun `the morning digest texts are written out, and hold every title`() {
        InventedMornings.all.forEach { (case, request) ->
            val prompt = MorningPrompts.digestPrompt(request)
            write(case, prompt)
            request.groups.flatMap { it.titles }.forEach { assertTrue("$case lost \"$it\"", it in prompt.message) }
        }
    }

    @Test
    fun `the texts of the questions about a transcript are written out, and the Pi cuts nothing`() {
        InventedProgrammes.all.forEach { (case, asked) ->
            val sent = asked.sent()
            val request = TranscriptAskRequest(asked.programme.title, asked.programme.durationSec, asked.question, sent)
            write(case, TranscriptPrompts.askPrompt(request))
            File(folder, "ask-about-video/$case/right.txt")
                .writeText("${asked.question}\n${asked.rightAnswer ?: "not said"}\n${asked.heardAt ?: "-"}\n")
            assertEquals("$case: the Pi cuts what was sent", sent, TranscriptText.fit(sent))
        }
    }

    @Test
    fun `a fact said in the question's own words reaches the model whole, however long the programme`() {
        val reached = InventedProgrammes.all.filterValues { it.heardAt != null }.mapValues { (_, asked) ->
            asked.sent().lines().any { it.startsWith("[${asked.heardAt}] ") && asked.said in it }
        }

        assertEquals("only other words miss it", setOf("3-hours-late-other-words"), reached.filterValues { !it }.keys)
        assertEquals(7, reached.size)
    }
}
