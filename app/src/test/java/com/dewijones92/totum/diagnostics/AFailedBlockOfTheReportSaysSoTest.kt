package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Breadcrumbs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

class AFailedBlockOfTheReportSaysSoTest {

    @Before
    fun clearTheTrail(): Unit = Breadcrumbs.clear()

    private val report = buildMap {
        block("network.metered") { put("network.metered", "true") }
        block("queue") {
            put("queue.size", "3")
            error("no answer from 192.0.2.7 for Someone")
        }
        block("home") { put("home.signedIn", "false") }
    }

    @Test
    fun `a block that fails says so in its place and the others are whole`() {
        assertEquals(
            mapOf(
                "network.metered" to "true",
                "queue.size" to "3",
                "queue" to "failed: IllegalStateException",
                "home.signedIn" to "false",
            ),
            report,
        )
    }

    @Test
    fun `the trail names the block and the kind of error, never the message`() {
        assertEquals("failed: IllegalStateException", report["queue"])

        val said = Breadcrumbs.snapshot().map { it.message }.single { "block of the report failed" in it }

        assertEquals("dewidebug the \"queue\" block of the report failed: IllegalStateException", said)
        assertFalse(report.values.any { "192.0.2.7" in it })
    }
}
