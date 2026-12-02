package com.dewijones92.totum.ytdlp.bridge

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ytdlp.EngineState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EngineStateAndWarmthJsonTest {

    private val logged = mutableListOf<Triple<Diag.Level, String, String>>()
    private var previous: Diag.Sink = Diag.sink

    @Before
    fun captureDiag() {
        previous = Diag.sink
        Diag.sink = Diag.Sink { level, tag, message, _ -> logged += Triple(level, tag, message) }
    }

    @After
    fun restoreDiag() {
        Diag.sink = previous
    }

    @Test
    fun `the bridge's engine state is read field by field`() {
        val state = parseEngineState(
            """{"ok":true,"warm":true,"solver_ready":true,"solver_player_cache":true,
               "shared_player_caches":true,"network_shared":false,"player_fetches":2,"player_parses":3,
               "solves":7,"preprocessed_players":["https://p/a.js","https://p/b.js"]}""",
        )

        assertTrue(state.warm)
        assertTrue(state.solverReady)
        assertTrue(state.solverPlayerCache)
        assertTrue(state.sharedPlayerCaches)
        assertFalse(state.networkShared)
        assertEquals(2, state.playerFetches)
        assertEquals(3, state.playerParses)
        assertEquals(7, state.solves)
        assertEquals(listOf("https://p/a.js", "https://p/b.js"), state.preprocessedPlayers)
    }

    @Test
    fun `a missing flag reads as off and a missing count as zero, never as a guess`() {
        val state = parseEngineState("""{"ok":true,"warm":true,"preprocessed_players":[null,"https://p/a.js"]}""")

        assertTrue(state.warm)
        assertFalse(state.solverReady)
        assertEquals(0, state.playerFetches)
        assertEquals(listOf("https://p/a.js"), state.preprocessedPlayers)
    }

    @Test
    fun `an engine state that is not ok is unknown, not a half-read one`() {
        assertEquals(EngineState.UNKNOWN, parseEngineState("""{"ok":false,"warm":true,"detail":"boom"}"""))
    }

    @Test
    fun `an engine state that is not JSON is unknown and says so in the log`() {
        assertEquals(EngineState.UNKNOWN, parseEngineState("Traceback (most recent call last)"))

        assertEquals(
            listOf(Triple(Diag.Level.WARN, "engine", "engine state returned unreadable JSON")),
            logged,
        )
    }

    @Test
    fun `a player warm-up reports whether it worked, whether it was already held and how long it took`() {
        val first = parsePlayerWarmth("""{"ok":true,"already":false,"ms":420}""")
        val again = parsePlayerWarmth("""{"ok":true,"already":true,"ms":3}""")

        assertTrue(first.ok)
        assertFalse(first.alreadyHeld)
        assertEquals(420L, first.tookMs)
        assertNull(first.detail)
        assertTrue(again.alreadyHeld)
        assertEquals(3L, again.tookMs)
    }

    @Test
    fun `a failed player warm-up carries the bridge's reason`() {
        val warmth = parsePlayerWarmth("""{"ok":false,"detail":"player download refused"}""")

        assertFalse(warmth.ok)
        assertEquals("player download refused", warmth.detail)
        assertEquals(0L, warmth.tookMs)
    }

    @Test
    fun `a player warm-up that is not JSON fails with a reason`() {
        val warmth = parsePlayerWarmth("not json")

        assertFalse(warmth.ok)
        assertEquals("unreadable JSON", warmth.detail)
    }

    @Test
    fun `solved n values come back keyed by challenge, and a null answer is left out`() {
        val solved = parseSolvedN("""{"ok":true,"solved":{"aaa":"AAA","bbb":null,"ccc":"CCC"}}""")

        assertEquals(mapOf("aaa" to "AAA", "ccc" to "CCC"), solved)
    }

    @Test
    fun `a solve with no solved object is empty rather than an error`() {
        assertEquals(emptyMap<String, String>(), parseSolvedN("""{"ok":true}"""))
    }

    @Test
    fun `a solve that is not ok is empty and logs why`() {
        assertEquals(
            emptyMap<String, String>(),
            parseSolvedN("""{"ok":false,"detail":"no JavaScript runtime bundled"}""")
        )

        assertTrue(
            logged.toString(),
            logged.any { (level, tag, message) ->
                level == Diag.Level.WARN && tag == "resolve" &&
                    message == "n solver failed: no JavaScript runtime bundled"
            },
        )
    }

    @Test
    fun `a solve that is not JSON is empty and logs that it was unreadable`() {
        assertEquals(emptyMap<String, String>(), parseSolvedN("<html>"))

        assertEquals(
            listOf(Triple(Diag.Level.WARN, "resolve", "n solver returned unreadable JSON")),
            logged,
        )
    }
}
