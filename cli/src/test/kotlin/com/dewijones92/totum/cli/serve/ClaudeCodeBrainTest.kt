package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.data.ask.AskKind
import com.dewijones92.totum.data.ask.AskRequest
import com.dewijones92.totum.data.ask.AskTurn
import com.dewijones92.totum.data.ask.CopyToVet
import com.dewijones92.totum.data.ask.Suggestion
import com.dewijones92.totum.data.ask.Taste
import com.dewijones92.totum.data.ask.VetItem
import com.dewijones92.totum.data.ask.VetRequest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeCodeBrainTest {

    private val grumbark = AskRequest(listOf(AskTurn("a Grumbark film for my toddler")))

    private fun envelope(structured: String?, isError: Boolean = false) = ProcessResult(
        0,
        """{"type":"result","subtype":"success","is_error":$isError,"num_turns":3,"total_cost_usd":0.01,""" +
            """"structured_output":${structured ?: "null"},"result":"x"}""",
        "",
        timedOut = false,
    )

    private val answer =
        """{"suggestions":[{"kind":"film","title":"The Grumbark","year":2009,"why":"the original",""" +
            """"searchWords":"The Grumbark 2009","alreadyHave":false}]}"""

    @Test
    fun `the structured answer becomes suggestions`() = runTest {
        val brain = claudeCodeBrain(run = { _, _, _ -> envelope(answer) })
        val got = brain.suggest(grumbark).suggestions.single()
        assertEquals(AskKind.FILM, got.kind)
        assertEquals("The Grumbark (2009)", got.label)
    }

    @Test
    fun `suggesting may search the web and vetting may use no tool at all`() = runTest {
        val calls = mutableListOf<List<String>>()
        val brain = claudeCodeBrain(model = "haiku", run = { args, _, _ ->
            calls += args
            if (args.any { "verdicts" in it }) envelope("""{"verdicts":[]}""") else envelope(answer)
        })
        brain.suggest(grumbark)
        brain.vet(VetRequest(listOf(VetItem(Suggestion(AskKind.FILM, "Zib", 2018, "w", "Zib 2018"), emptyList()))))
        val tools = calls.map { it[it.indexOf("--tools") + 1] }
        assertEquals(listOf("WebSearch,WebFetch", ""), tools)
        assertTrue(calls.all { it[it.indexOf("--model") + 1] == "haiku" && "--strict-mcp-config" in it })
        assertTrue("every call is at medium effort", calls.all { it[it.indexOf("--effort") + 1] == "medium" })
    }

    @Test
    fun `a malformed answer is asked again once`() = runTest {
        var attempts = 0
        val brain = claudeCodeBrain(run = { _, _, _ ->
            attempts++
            if (attempts == 1) envelope("""{"suggestions":[{"kind":"opera"}]}""") else envelope(answer)
        })
        assertEquals("The Grumbark", brain.suggest(grumbark).suggestions.single().title)
        assertEquals(2, attempts)
    }

    @Test
    fun `two failures in a row are reported, not retried for ever`() = runTest {
        var attempts = 0
        val brain = claudeCodeBrain(run = { _, _, _ ->
            attempts++
            ProcessResult(-1, "", "", timedOut = true)
        })
        val failure = runCatching { brain.suggest(grumbark) }.exceptionOrNull()
        assertTrue(failure is BrainFailure && "timed out" in failure.message.orEmpty())
        assertEquals(2, attempts)
    }

    @Test
    fun `an error envelope says why`() = runTest {
        val brain = claudeCodeBrain(run = { _, _, _ -> envelope(null, isError = true) })
        val failure = runCatching { brain.suggest(grumbark) }.exceptionOrNull()
        assertTrue(failure?.message.orEmpty().startsWith("no structured answer"))
    }

    @Test
    fun `the message carries the conversation and what is already there`() {
        val text = Prompts.suggestMessage(
            AskRequest(
                listOf(AskTurn("a Grumbark film", listOf("Zib (2018)")), AskTurn("something newer")),
                have = listOf("The Grumbark (2009)"),
            ),
        )
        assertTrue("Newest message: something newer" in text)
        assertTrue("they said \"a Grumbark film\"; suggested: Zib (2018)" in text)
        assertTrue("Already have: The Grumbark (2009)" in text)
    }

    @Test
    fun `the message carries earlier replies and the family's taste`() {
        val text = Prompts.suggestMessage(
            AskRequest(
                listOf(
                    AskTurn("happy funk", listOf("Radio · Happy funk"), reply = "Here is a funk radio"),
                    AskTurn("more 70s")
                ),
                taste = Taste(
                    channels = listOf("Bare and Buoyant"),
                    shows = listOf("The Rest Is Potatoes"),
                    artists = listOf("Jaxon 5"),
                    albums = listOf("ABC"),
                    songs = listOf("September"),
                    played = listOf("Pond Show"),
                ),
            ),
        )
        assertTrue("you answered \"Here is a funk radio\"" in text)
        assertTrue("YouTube channels they subscribe to: Bare and Buoyant" in text)
        assertTrue("Podcasts they follow: The Rest Is Potatoes" in text)
        assertTrue("Artists they follow: Jaxon 5" in text)
        assertTrue("Albums they saved: ABC" in text)
        assertTrue("Songs they like: September" in text)
        assertTrue("Most played lately: Pond Show" in text)
    }

    @Test
    fun `the starred and liked titles reach the web call, and what the app said is marked as data`() {
        val text = Prompts.suggestMessage(
            AskRequest(
                listOf(AskTurn("films like what I have starred")),
                taste = Taste(starred = listOf("Thimble 1984"), liked = listOf("A liked video")),
                fromApp = "You watched The Mallet",
            ),
        )
        assertTrue("Items they starred: Thimble 1984" in text)
        assertTrue("Videos they liked: A liked video" in text)
        assertTrue("From their own app: You watched The Mallet" in text)
    }

    @Test
    fun `no line about their own app appears when there is nothing from it`() {
        val text = Prompts.suggestMessage(AskRequest(listOf(AskTurn("a film"))))
        assertTrue("From their own app" !in text)
    }

    @Test
    fun `the answer may be music, a radio or the latest from a channel, with a reply`() = runTest {
        val music = """{"reply":"Funk it is","suggestions":[""" + listOf(
            pick("radio", "Happy funk", "September Earth Wine & Firs; Dane Town Wulfbeck"),
            pick("latest", "Bare and Buoyant", "Bare and Buoyant"),
            pick("song", "September", "September Earth Wine & Firs"),
        ).joinToString(",") + "]}"
        val brain = claudeCodeBrain(run = { _, _, _ -> envelope(music) })
        val got = brain.suggest(grumbark)
        assertEquals("Funk it is", got.reply)
        assertEquals(listOf(AskKind.RADIO, AskKind.LATEST, AskKind.SONG), got.suggestions.map { it.kind })
        listOf("song", "album", "artist", "radio", "latest", "\"reply\"").forEach {
            assertTrue("schema admits $it", it in Prompts.SUGGEST_SCHEMA)
        }
    }

    @Test
    fun `vetting numbers every copy`() {
        val text = Prompts.vetMessage(
            VetRequest(
                listOf(
                    VetItem(
                        Suggestion(AskKind.FILM, "Skrel", 2001, "fav", "Skrel 2001"),
                        listOf(CopyToVet("Skrel.2001.1080p", 2_000_000_000), CopyToVet("Skrel 2 2004")),
                    ),
                ),
            ),
        )
        assertTrue("Item 0: film \"Skrel (2001)\"" in text)
        assertTrue("  copy 0: Skrel.2001.1080p · 2.00 GB" in text)
        assertTrue("  copy 1: Skrel 2 2004" in text)
    }

    @Test
    fun `a home server not signed in to Claude says so once, without retrying`() = runTest {
        var attempts = 0
        val brain = claudeCodeBrain(run = { _, _, _ ->
            attempts++
            ProcessResult(
                1,
                """{"type":"result","subtype":"success","is_error":true,""" +
                    """"result":"Not logged in · Please run /login"}""",
                "",
                timedOut = false,
            )
        })
        val failure = runCatching { brain.suggest(grumbark) }.exceptionOrNull()
        assertEquals("The home server isn't signed in to Claude yet", failure?.message)
        assertEquals(1, attempts)
    }

    private fun pick(kind: String, title: String, words: String) =
        """{"kind":"$kind","title":"$title","year":null,"why":"fits","searchWords":"$words","alreadyHave":false}"""
}
