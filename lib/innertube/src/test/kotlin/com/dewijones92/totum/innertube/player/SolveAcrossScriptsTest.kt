package com.dewijones92.totum.innertube.player

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class SolveAcrossScriptsTest {

    private val tv = "https://www.youtube.com/s/player/b485e332/tv-player-ias.vflset/tv-player-ias.js"
    private val web = "https://www.youtube.com/s/player/b485e332/player_ias.vflset/en_US/base.js"
    private val asked = mutableListOf<Pair<String, List<String>>>()
    private val logged = mutableListOf<String>()
    private var previous: Diag.Sink = Diag.sink

    @Before
    fun captureDiag() {
        previous = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "resolve") logged += message }
    }

    @After
    fun restoreDiag() {
        Diag.sink = previous
    }

    private suspend fun solve(
        challenges: List<String>,
        urls: List<String>,
        answer: (List<String>, String) -> Map<String, String>,
    ) = solveAcrossScripts("n parameter", challenges, urls) { remaining, url ->
        asked += url to remaining
        answer(remaining, url)
    }

    @Test
    fun `the first script that answers everything is the only one asked`() = runBlocking {
        val solved = solve(listOf("a", "b"), listOf(tv, web)) { c, _ -> c.associateWith { "$it!" } }

        assertEquals(mapOf("a" to "a!", "b" to "b!"), solved)
        assertEquals(listOf(tv to listOf("a", "b")), asked)
    }

    @Test
    fun `the next script is asked only for what the one before left unsolved`() = runBlocking {
        val solved = solve(listOf("a", "b"), listOf(tv, web)) { c, url ->
            if (url == tv) mapOf("a" to "a!") else c.associateWith { "$it?" }
        }

        assertEquals(mapOf("a" to "a!", "b" to "b?"), solved)
        assertEquals(listOf(tv to listOf("a", "b"), web to listOf("b")), asked)
    }

    @Test
    fun `a script that throws is skipped and the next one is asked for everything`() = runBlocking {
        val solved = solve(listOf("a"), listOf(tv, web)) { c, url ->
            if (url == tv) error("qjs died") else c.associateWith { "$it?" }
        }

        assertEquals(mapOf("a" to "a?"), solved)
        assertEquals(listOf(tv to listOf("a"), web to listOf("a")), asked)
    }

    @Test
    fun `a cancelled solve is cancelled, not turned into a fallback`() {
        try {
            runBlocking { solve(listOf("a"), listOf(tv, web)) { _, _ -> throw CancellationException("gone") } }
            fail("the cancellation must reach the caller")
        } catch (expected: CancellationException) {
            assertEquals(listOf(tv to listOf("a")), asked)
        }
    }

    @Test
    fun `each attempt is logged with the script, the counts and the time, and a hand-over says why`() = runBlocking {
        solve(listOf("a", "b"), listOf(tv, web)) { c, url -> if (url == tv) emptyMap() else c.associateWith { "x" } }

        val lines = logged.filter { "dewidebug" in it }
        assertTrue(
            lines.toString(),
            lines[0].matches(
                Regex("""dewidebug solving n parameter\(s\): b485e332/tv-player-ias.js answered 0 of 2 in \d+ms""")
            )
        )
        assertEquals(
            "dewidebug solving n parameter(s): b485e332/tv-player-ias.js left 2 of 2 unsolved, " +
                "trying b485e332/base.js",
            lines[1],
        )
        assertTrue(
            lines.toString(),
            lines[2].matches(Regex("""dewidebug solving n parameter\(s\): b485e332/base.js answered 2 of 2 in \d+ms"""))
        )
        assertEquals(3, lines.size)
    }

    @Test
    fun `when no script solves a challenge the log says so, naming every script tried`() = runBlocking {
        val solved = solve(listOf("a"), listOf(tv, web)) { _, _ -> emptyMap() }

        assertEquals(emptyMap<String, String>(), solved)
        assertEquals(
            "dewidebug solving n parameter(s): 1 of 1 still unsolved after 2 script(s): " +
                "b485e332/tv-player-ias.js, b485e332/base.js",
            logged.last(),
        )
    }
}
