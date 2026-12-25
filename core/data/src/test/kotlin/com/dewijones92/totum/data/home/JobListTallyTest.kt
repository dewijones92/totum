package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JobListTallyTest {

    private val said = mutableListOf<String>()
    private val before = Diag.sink
    private var nowMs = 0L
    private val tally = JobListTally("the list", clock = { nowMs }, everyMs = 60_000)

    init {
        Diag.sink = Diag.Sink { _, _, message, _ -> said += message }
    }

    @After
    fun putTheSinkBack() {
        Diag.sink = before
    }

    @Test
    fun `many answers make one line a period, with the whole ones and the bytes counted`() {
        tally.count(whole = true, bytes = 10_240, sentBytes = 2_048)
        repeat(20) { tally.count(whole = false, bytes = 1_024, sentBytes = 1_024) }
        assertEquals(emptyList<String>(), said)

        nowMs = 60_000
        tally.count(whole = false, bytes = 1_024, sentBytes = 1_024)
        tally.count(whole = false, bytes = 1_024, sentBytes = 1_024)

        assertEquals(
            listOf(
                "dewidebug 📋 the list, last 1 min: 22 answer(s), 1 with the whole list and 21 with only what " +
                    "changed, 31 KB of JSON sent as 23 KB",
            ),
            said,
        )
        assertEquals(
            "23 answer(s), 1 with the whole list and 22 with only what changed, 32 KB of JSON sent as 24 KB",
            tally.words(),
        )
    }

    @Test
    fun `a number is read back as it was written, and anything else is no number`() {
        assertEquals(JobListNumber("ab12", 7), JobListNumber.of(JobListNumber("ab12", 7).text))
        listOf(null, "", "ab12", "ab12.", ".7", "ab12.x", "a.b.7").forEach { assertNull(it, JobListNumber.of(it)) }
    }
}
