package com.dewijones92.totum.jobs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LastRunTest {

    @Test
    fun `a detail holding the separator survives encoding and decoding whole`() {
        val run = LastRun(
            ranAtMs = 1_000,
            succeeded = true,
            detail = "copied 3|skipped 1|a|b",
            lastSucceededAtMs = 1_000
        )

        assertEquals(run, LastRun.decoded(run.encoded()))
    }

    @Test
    fun `a detail that starts or ends with the separator is kept exactly`() {
        for (detail in listOf("|", "||", "|x", "x|", "|x|")) {
            val run = LastRun(5, false, detail, null)

            assertEquals(detail, LastRun.decoded(run.encoded())?.detail)
        }
    }

    @Test
    fun `an empty detail and a never-succeeded run round trip`() {
        val run = LastRun(ranAtMs = 7, succeeded = false, detail = "", lastSucceededAtMs = null)

        assertEquals(run, LastRun.decoded(run.encoded()))
        assertNull(LastRun.decoded(run.encoded())?.lastSucceededAtMs)
    }

    @Test
    fun `the stored text is the four fields in a fixed order with minus one for never`() {
        assertEquals("100|true|-1|ok", LastRun(100, true, "ok", null).encoded())
        assertEquals("100|false|40|no|route", LastRun(100, false, "no|route", 40).encoded())
    }

    @Test
    fun `text from an older or damaged store reads as no run rather than a crash`() {
        for (text in listOf(
            "",
            "1|true|2",
            "x|true|2|d",
            "1|yes|2|d",
            "1|True|2|d",
            "1|true|y|d",
            "1|true||d",
            "nonsense"
        )) {
            assertNull("'$text' should not decode", LastRun.decoded(text))
        }
    }

    @Test
    fun `a stored minus one reads back as never succeeded and any other value is kept`() {
        assertNull(LastRun.decoded("9|true|-1|d")?.lastSucceededAtMs)
        assertEquals(0L, LastRun.decoded("9|true|0|d")?.lastSucceededAtMs)
        assertEquals(3L, LastRun.decoded("9|true|3|d")?.lastSucceededAtMs)
    }
}
