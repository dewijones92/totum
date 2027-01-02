package com.dewijones92.totum.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import java.util.TimeZone

class RetryClockWordingTest {

    private val resourceFiles = File("src/main/res/values").listFiles { f -> f.extension == "xml" }.orEmpty().toList()
    private val stringPattern = Regex("""<string name="([^"]+)">([^<]*)</string>""")
    private val strings = resourceFiles
        .flatMap { stringPattern.findAll(it.readText()) }
        .associate { it.groupValues[1] to it.groupValues[2] }

    @Test
    fun everyRetryLineNamesAClockTimeNeverACountdownBuiltOnce() {
        val retryLines = strings.filterKeys { "retry" in it || "retrying" in it }
        assertTrue("expected to find the retry strings, found ${retryLines.keys}", retryLines.size >= 4)

        val countdowns = retryLines.filterValues { Regex(""" in %\d[$]s""").containsMatchIn(it) }

        assertEquals(
            "these retry strings still say 'in <wait>', which goes stale the moment it is drawn",
            emptyMap<String, String>(),
            countdowns,
        )
    }

    @Test
    fun noWaitLengthPluralsRemain() {
        val plurals = resourceFiles
            .flatMap { Regex("""<plurals name="([^"]+)"""").findAll(it.readText()) }
            .map { it.groupValues[1] }

        assertEquals(emptyList<String>(), plurals.filter { it.startsWith("downloads_wait_") })
    }

    @Test
    fun theClockTimeIsShortAndInTheZoneAsked() {
        val atMs = 1_796_394_720_000L

        assertEquals("14:32", clockTime(Locale.UK, atMs, TimeZone.getTimeZone("UTC")))
        assertEquals("15:32", clockTime(Locale.UK, atMs, TimeZone.getTimeZone("Europe/Paris")))
    }

    @Test
    fun localDateAndTimeRespectsTwelveAndTwentyFourHourSettingsAndZone() {
        val at = Instant.parse("2026-12-30T14:32:00Z")

        assertEquals("30 Dec 2026, 14:32", localDateAndTime(at, Locale.UK, ZoneOffset.UTC, is24Hour = true))
        assertEquals("Dec 30, 2026, 14:32", localDateAndTime(at, Locale.US, ZoneOffset.UTC, is24Hour = true))
        assertEquals("Dec 30, 2026, 2:32 PM", localDateAndTime(at, Locale.US, ZoneOffset.UTC, is24Hour = false))
        assertEquals(
            "30 Dec 2026, 15:32",
            localDateAndTime(at, Locale.UK, ZoneId.of("Europe/Paris"), is24Hour = true),
        )
        assertEquals("30 Dec 2026, 14:32", localDateAndTime(at, Locale.UK, ZoneOffset.UTC, is24Hour = null))
    }
}
