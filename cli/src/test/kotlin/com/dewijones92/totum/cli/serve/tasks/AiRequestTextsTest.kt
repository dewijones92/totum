package com.dewijones92.totum.cli.serve.tasks

import com.dewijones92.totum.data.digest.TranscriptAskRequest
import com.dewijones92.totum.data.digest.TranscriptText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AiRequestTextsTest {

    private val folder = File("build/reports/tests/ai-requests")

    private fun write(case: String, version: String, prompt: AiPrompt) {
        val at = File(folder, "${prompt.what}/$case/$version").apply { mkdirs() }
        File(at, "system.txt").writeText(prompt.system)
        File(at, "message.txt").writeText(prompt.message)
        File(at, "schema.json").writeText(prompt.schema)
    }

    @Test
    fun `the morning digest texts are written out`() {
        InventedMornings.all.forEach { (case, request) ->
            val now = MorningPrompts.digestPrompt(request)
            write(case, "now", now)
            write(
                case,
                "before",
                now.copy(system = AsSentToday.DIGEST_SYSTEM, message = AsSentToday.digestMessage(request)),
            )
            request.groups.flatMap { it.titles }.forEach { assertTrue("$case lost \"$it\"", it in now.message) }
        }
    }

    @Test
    fun `the texts of the questions about a transcript are written out`() {
        InventedProgrammes.all.forEach { (case, asked) ->
            val programme = asked.programme
            val blocks = TranscriptText.blocks(programme.cues())
            val whole = TranscriptText.render(blocks, Int.MAX_VALUE)
            fun request(sent: String, shortened: Boolean) = TranscriptPrompts.askPrompt(
                TranscriptAskRequest(programme.title, programme.durationSec, asked.question, sent, shortened),
            )
            val sent = TranscriptText.forQuestion(blocks, asked.question)
            write(case, "now", request(sent, shortened = sent != whole))
            if (sent != whole) {
                write(case, "stamps-counted", request(sent, shortened = false))
                write(case, "before", request(AsSentToday.forQuestion(blocks, asked.question), shortened = false))
            }
            File(folder, "ask-about-video/$case/right.txt")
                .writeText("${asked.question}\n${asked.rightAnswer ?: "not said"}\n${asked.heardAt ?: "-"}\n")
            File(folder, "ask-about-video/$case/whole.txt").writeText(whole)
            assertEquals("$case: the Pi cuts what was sent", sent, TranscriptText.fit(sent))
        }
    }

    @Test
    fun `an invented programme says its facts where the question file says it does`() {
        InventedProgrammes.all.filterValues { it.heardAt != null }.forEach { (case, asked) ->
            val whole = TranscriptText.render(TranscriptText.blocks(asked.programme.cues()), Int.MAX_VALUE)
            val line = whole.lines().firstOrNull { it.startsWith("[${asked.heardAt}] ") }
            assertTrue("$case: nothing at ${asked.heardAt}", line != null)
            assertTrue("$case: \"${asked.said}\" is not at ${asked.heardAt}", asked.said in line!!)
        }
    }
}
