package com.dewijones92.totum.cli.serve.ai

import com.dewijones92.totum.cli.narrates
import com.dewijones92.totum.cli.serve.AskServer
import com.dewijones92.totum.cli.serve.AskStates
import com.dewijones92.totum.cli.serve.ProcessResult
import com.dewijones92.totum.cli.serve.PromptBrain
import com.dewijones92.totum.cli.serve.RoutedAsk
import com.dewijones92.totum.cli.serve.tasks.AiTask
import com.dewijones92.totum.cli.serve.tasks.AiTaskRoutes
import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.state.AskStateEnvelope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class NoWordsInTheLogTest {

    private val dir = Files.createTempDirectory("no-words").toFile()
    private val said = CopyOnWriteArrayList<String>()
    private val before = Diag.sink
    private val scope = OwnedScope()

    @Volatile private var route = "app"

    @Volatile private var answer = ""

    init {
        Diag.sink = Diag.Sink { _, tag, message, error -> said += "[$tag] $message — $error" }
    }

    private val usage = UsageLog(dir.resolve("ai-usage.jsonl"))
    private val claude = ClaudeCodeCompleter(
        run = { args, _, _ ->
            val routing = args.any { "webNeedsAppData" in it }
            ProcessResult(0, if (routing) routed() else answer, "$ANSWERED on the error line", false)
        },
        runIn = { _, _, _, _ -> ProcessResult(0, "$JQ\n$answer", "", false) },
        record = usage::record,
    )
    private val aiService = AiServer(claude, usage, "haiku").start(0)
    private val brain = PromptBrain(RemoteCompleter("http://127.0.0.1:${aiService.address.port}", OkHttpClient()))
    private val states = AskStates().apply { put("snapshot-0001", AskStateEnvelope(EMPTY, EMPTY)) }
    private val home = AskServer(
        brain,
        scope,
        more = listOf(AiTaskRoutes(mapOf("echo" to AiTask { error("could not read $it") }), scope)),
        ask = RoutedAsk(brain, states)::answer,
    ).start(0)

    @After
    fun stop() {
        home.stop(0)
        aiService.stop(0)
        scope.shutDown()
        Diag.sink = before
        dir.deleteRecursively()
    }

    private fun routed() = result(
        """"structured_output":{"route":"$route","appQuestion":"$ASKED","webQuestion":"$ASKED",""" +
            """"webNeedsAppData":true,"why":"$ANSWERED"}"""
    )

    private fun result(rest: String, error: Boolean = false) =
        """{"type":"result","subtype":"success","is_error":$error,"num_turns":1,"result":"$ANSWERED",$rest}"""

    private fun post(path: String, body: String) = OkHttpClient().newCall(
        Request.Builder().url("http://127.0.0.1:${home.address.port}$path").post(body.toRequestBody()).build()
    ).execute().use { it.code }

    private fun waitFor(line: String) {
        repeat(WAIT_TICKS) { if (said.none { line in it }) Thread.sleep(TICK_MS) }
        assertTrue("$line is not in\n${said.joinToString("\n")}", said.any { line in it })
    }

    private fun assertNoWords() {
        val telling = said.filter { ASKED in it || ANSWERED in it }
        assertEquals("the log holds what was asked or answered", emptyList<String>(), telling)
    }

    private fun askAndWait(state: String) {
        val asked = """{"turns":[{"request":"$ASKED"}],"stateId":"snapshot-0001"}"""
        assertEquals(ACCEPTED, post("/ask", asked))
        waitFor(" $state in ")
    }

    @Test
    fun `a question answered from the app leaves its length and its cost in the log, and none of its words`() {
        answer = result(""""structured_output":{"reply":"$ANSWERED","cards":[]}""")

        askAndWait("DONE")

        waitFor("tool call 1: ")
        waitFor("asks for state")
        waitFor("by claude in")
        assertNoWords()
    }

    @Test
    fun `an answer of the wrong shape is a failure with a name, and none of its words`() {
        answer = result(""""structured_output":{"reply":["$ANSWERED"]}""")

        askAndWait("FAILED")

        waitFor("AnswerDidNotFit")
        waitFor("reports a problem with state")
        assertNoWords()
    }

    @Test
    fun `a model that says no, or says nothing readable, is a failure in both logs, and none of its words`() {
        answer = result(""""structured_output":null""", error = true)
        askAndWait("FAILED")
        waitFor("no structured answer (success)")
        waitFor("the AI service said 502")
        assertTrue(said.toString(), said.any { "[ai] ask-state state" in it && "failed after" in it })

        answer = "$ANSWERED is no json"
        said.clear()
        askAndWait("FAILED")
        waitFor("unreadable output of")
        assertNoWords()
    }

    @Test
    fun `when both halves of a question fail, neither half's words are in the log`() {
        route = "both"
        answer = result(""""structured_output":null""", error = true)

        askAndWait("FAILED")

        waitFor("both halves failed")
        assertNoWords()
    }

    @Test
    fun `a request that cannot be read, and a job that breaks, are told by their length`() {
        assertEquals(BAD_REQUEST, post("/ask", """{"turns":"$ASKED"}"""))
        assertEquals(ACCEPTED, post("/ai/echo", ASKED))
        waitFor("echo job")
        waitFor("FAILED in")
        waitFor("IllegalStateException with")
        assertNoWords()
    }

    @Test
    fun `a problem the filer reports is told by its length, for it names a file`() = runBlocking {
        brain.refused("file", "plan for \"$ASKED\" refused")

        waitFor("reports a problem with file")
        assertNoWords()
    }

    @Test
    fun `both services tell what they do, and a command for a person only when asked to`() {
        assertTrue(narrates("serve", null))
        assertTrue(narrates("ai-serve", null))
        assertFalse(narrates("search", null))
        assertTrue(narrates("search", "1"))
    }

    private companion object {
        const val ASKED = "wombat-question"
        const val ANSWERED = "wombat-answer"
        const val ACCEPTED = 202
        const val BAD_REQUEST = 400
        const val WAIT_TICKS = 200
        const val TICK_MS = 25L
        val EMPTY = JsonObject(emptyMap())
        val JQ = """{"type":"assistant","message":{"content":[{"type":"tool_use","name":"Bash",""" +
            """"input":{"command":"jq '.queue | $ASKED' state.json"}}]}}"""
    }
}
