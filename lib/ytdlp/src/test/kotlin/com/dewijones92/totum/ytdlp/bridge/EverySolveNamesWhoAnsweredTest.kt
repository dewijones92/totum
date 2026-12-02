package com.dewijones92.totum.ytdlp.bridge

import com.dewijones92.totum.common.Diag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EverySolveNamesWhoAnsweredTest {

    private val logged = mutableListOf<Pair<Diag.Level, String>>()
    private var previous: Diag.Sink = Diag.sink

    @Before
    fun captureDiag() {
        previous = Diag.sink
        Diag.sink = Diag.Sink { level, tag, message, _ -> if (tag == "engine") logged += level to message }
    }

    @After
    fun restoreDiag() {
        Diag.sink = previous
    }

    @Test
    fun `a solve nobody could answer names every solver it went through, with what each said and how long it took`() {
        parseSolvedN(
            """{"ok":true,"solved":{},"solvers":[
              {"provider":"AndroidV8","requests":1,"solved":0,"ms":1580,
               "error":"v8 failed: IllegalStateException: EvaluationFailedException: addOnDisposeCallback"},
              {"provider":"QuickJS","requests":1,"solved":0,"ms":6021,"error":"no solutions"}]}""",
        )

        val line = logged.map { it.second }.single { "solvers" in it }
        assertEquals(
            "dewidebug solvers: AndroidV8 solved 0 of 1 request(s) in 1580ms " +
                "(v8 failed: IllegalStateException: EvaluationFailedException: addOnDisposeCallback) -> " +
                "QuickJS solved 0 of 1 request(s) in 6021ms (no solutions); nobody answered",
            line,
        )
        assertEquals("nobody answering is a warning", Diag.Level.WARN, logged.single { "solvers" in it.second }.first)
    }

    @Test
    fun `a solve names the solver that answered`() {
        parseSolvedN(
            """{"ok":true,"solved":{"a":"b"},"solvers":[
              {"provider":"AndroidV8","requests":1,"solved":1,"ms":21,"error":null}]}""",
        )

        val entry = logged.single { "solvers" in it.second }
        assertEquals(
            "dewidebug solvers: AndroidV8 solved 1 of 1 request(s) in 21ms; answered by AndroidV8",
            entry.second
        )
        assertEquals(Diag.Level.INFO, entry.first)
    }

    @Test
    fun `a bridge that reports no solvers breaks nothing and says nothing`() {
        val solved = parseSolvedN("""{"ok":true,"solved":{"a":"b"}}""")

        assertEquals(mapOf("a" to "b"), solved)
        assertTrue(logged.toString(), logged.none { "solvers" in it.second })
    }
}
