package com.dewijones92.totum.cli.serve.ai

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId

/** The health answer says how today is going: it agrees with the log without reading it whole each time (ADR 271). */
class TodaysTallyTest {
    private val dir = Files.createTempDirectory("tally").toFile()
    private val file = dir.resolve("ai-usage.jsonl")
    private val zone = ZoneId.of("Europe/London")
    private var reads = 0
    private val usage = usageLog()
    private var now = Instant.parse("2026-07-01T12:00:00Z").toEpochMilli()

    private fun usageLog() = UsageLog(file, zone) {
        reads++
        it.readLines()
    }

    @After
    fun clean() {
        dir.deleteRecursively()
    }

    private fun call(ok: Boolean = true, atMs: Long = now) =
        UsageRecord(atMs, "totum-fetch", "suggest", ok, tookMs = 10)

    private fun assertTallyMatchesTheLog(log: UsageLog = usage) {
        val tally = log.today(now)
        val day = summarise(UsageLog(file, zone).read(), 1, now, zone).days.single()
        assertEquals(day.calls to day.failures, tally.calls to tally.failures)
    }

    @Test
    fun `hundreds of health answers and calls read the log once`() {
        usage.record(call())

        repeat(300) { n ->
            usage.record(call(ok = n % 3 != 0))
            assertTallyMatchesTheLog()
        }

        assertEquals(1, reads)
    }

    @Test
    fun `a new process counts what the last one wrote`() {
        repeat(3) { usage.record(call(ok = it != 0)) }

        val tally = usageLog().today(now)

        assertEquals(3 to 1, tally.calls to tally.failures)
    }

    @Test
    fun `the day turns over at midnight in London, not in UTC`() {
        now = Instant.parse("2026-07-01T22:59:00Z").toEpochMilli()
        usage.record(call())
        assertEquals(1, usage.today(now).calls)

        now += 2 * 60_000
        assertEquals(0, usage.today(now).calls)
        usage.record(call(atMs = now - 5 * 60_000))
        usage.record(call())

        assertEquals(1, usage.today(now).calls)
        assertTallyMatchesTheLog()
        assertEquals(2, reads)
    }

    @Test
    fun `a log somebody else changed is read again`() {
        usage.record(call())
        assertEquals(1, usage.today(now).calls)

        usageLog().record(call(ok = false))
        assertTallyMatchesTheLog()
        usageLog().record(call())
        usage.record(call())
        assertTallyMatchesTheLog()
        file.delete()

        assertEquals(0, usage.today(now).calls)
    }
}
