package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetStartTimes
import com.dewijones92.totum.data.targets.TargetState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TargetAnswerLogTest {

    private val lines = mutableListOf<String>()
    private lateinit var sinkBefore: Diag.Sink

    @Before
    fun listen() {
        sinkBefore = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> if ("last start" in message) lines += message }
    }

    @After
    fun stopListening() {
        Diag.sink = sinkBefore
    }

    private fun state(id: String, kind: TargetKind, start: TargetStartTimes?) =
        TargetState(Target(id, id, kind), lastStart = start)

    private val start = TargetStartTimes("aaaaaaaaaaa", 5_000, 100, 200, 50, 300, 250, 400, 950, 600)

    @Test
    fun `where the Pi's time went is logged once for each start, for a TV and a speaker alike`() {
        val log = TargetAnswerLog()

        repeat(3) {
            log.note(state("tv", TargetKind.TV, start))
            log.note(state("bar", TargetKind.SPEAKER, start))
        }
        log.note(state("bar", TargetKind.SPEAKER, start.copy(sentAtMs = 9_000)))

        assertEquals(lines.toString(), 3, lines.size)
        assertTrue(lines.first(), "playing 1550ms after the Pi was asked" in lines.first())
        assertTrue(lines.first(), "resolve=300ms" in lines.first())
        assertEquals(2, lines.count { "bar:" in it })
    }

    @Test
    fun `an older Pi that says nothing about its start logs nothing`() {
        TargetAnswerLog().note(state("tv", TargetKind.TV, null))

        assertEquals(emptyList<String>(), lines)
    }
}
