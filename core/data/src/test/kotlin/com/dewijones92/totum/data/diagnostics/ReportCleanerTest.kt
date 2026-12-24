package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.common.ReportRedactor
import org.junit.Assert.assertEquals
import org.junit.Test

class ReportCleanerTest {

    private val cleaner = ReportCleaner(
        ReportRedactor(listOf("made-up-home-token"), listOf("home.test"), keepIdentifiers = true),
    )

    @Test
    fun `every field stays and only what is secret changes`() {
        val report = """{"kind":"crash","gitCommit":"3e002b0af","heapUsedMb":61,"handled":false,"cause":null,""" +
            """"installId":"123e4567-e89b-12d3-a456-426614174000",""" +
            """"exception":"java.lang.IllegalStateException","stackTrace":"at a.b.C(D.kt:12)\n\tat e.f(G.kt:3)",""" +
            """"events":[{"at":"21:03:48.123","tag":"play","message":"MESSAGE"}],"state":{"token.kind":"VALUE"}}"""
        val cleaned = cleaner.clean(
            report.replace("MESSAGE", "GET https://cdn.example.net/ep/42.mp3?key=q1 with made-up-home-token")
                .replace("VALUE", """token=\"t1\""""),
        )

        assertEquals(
            report.replace("MESSAGE", "GET https://cdn.example.net/ep/42.mp3 with <secret>")
                .replace("VALUE", """token=\"<redacted>\""""),
            cleaned.text,
        )
        assertEquals(2, cleaned.changedValues)
    }

    @Test
    fun `a picture's bytes are left alone`() {
        val report = """{"screenshots":[{"name":"1.jpg","base64":"${"0123456789abcdef".repeat(4)}"}]}"""

        assertEquals(report, cleaner.clean(report).text)
        assertEquals(0, cleaner.clean(report).changedValues)
    }

    @Test
    fun `cleaning again changes nothing`() {
        val once = cleaner.clean("""{"note":"password: \"p q\" from 192.0.2.9 and 2001:db8::7"}""").text

        assertEquals("""{"note":"password: \"<redacted>\" from <address> and <address>"}""", once)
        assertEquals(once, cleaner.clean(once).text)
    }

    @Test
    fun `a value the redactor fails on is left out by name, and the rest of the report goes`() {
        val fails = ReportCleaner { text -> if ("made-up" in text) throw StackOverflowError(text) else text }

        val cleaned = fails.clean("""{"kind":"crash","events":["one","a made-up value"],"heapUsedMb":61}""")

        assertEquals(
            """{"kind":"crash","events":["one","⚠️ left out: it could not be checked """ +
                """(15 characters, StackOverflowError)"],"heapUsedMb":61}""",
            cleaned.text,
        )
        assertEquals(1, cleaned.uncheckedValues)
        assertEquals(0, cleaned.changedValues)
    }

    @Test
    fun `text that is not JSON and that the redactor fails on is replaced by a report that says so`() {
        val cleaned = ReportCleaner { throw StackOverflowError(it) }.clean("made-up text")

        assertEquals(
            """{"kind":"unchecked","note":"⚠️ left out: it could not be checked """ +
                """(12 characters, StackOverflowError)"}""",
            cleaned.text,
        )
        assertEquals(1, cleaned.uncheckedValues)
    }

    @Test
    fun `a report that is not JSON is cleaned as text`() {
        assertEquals("""{"note":"<secret>""", cleaner.clean("""{"note":"made-up-home-token""").text)
        assertEquals("token=<redacted>", cleaner.clean("token=t1").text.trim('"'))
    }
}
