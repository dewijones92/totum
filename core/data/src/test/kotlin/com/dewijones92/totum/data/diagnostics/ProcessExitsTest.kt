package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.FirstUses
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant

class ProcessExitsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val now = Instant.parse("2026-12-22T06:12:00Z").toEpochMilli()
    private val marker = InMemoryExitMarker()
    private val reports = mutableListOf<ExitReport>()
    private val tracesAsked = mutableListOf<Int>()

    private fun exits() = ProcessExits(marker, nowMs = { now })

    private fun exit(reason: Int, atIso: String, pid: Int, importance: Int = 100, description: String? = null) =
        ProcessExit(
            reason = reason,
            description = description,
            status = 0,
            importance = importance,
            pssKb = 300L * 1024,
            rssKb = 410L * 1024,
            timestampMs = Instant.parse(atIso).toEpochMilli(),
            processName = "com.dewijones92.totum",
            pid = pid,
        )

    private val thisMorning = listOf(
        exit(3, "2026-12-22T06:06:26Z", 101, description = "lmk"),
        exit(0, "2026-12-22T06:08:18Z", 102),
        exit(5, "2026-12-22T06:10:00Z", 103),
        exit(6, "2026-12-22T06:11:45Z", 104, description = "Input dispatching timed out"),
    )

    private fun handle(
        held: List<ProcessExit>,
        write: (ExitReport) -> String? = {
            reports += it
            "r.json"
        }
    ) =
        exits().handle(held, readTrace = {
            tracesAsked += it.pid
            "trace of ${it.pid}".toByteArray()
        }, report = write)

    @Before
    fun setUp() {
        FirstUses.resetForTest()
        Breadcrumbs.clear()
    }

    @After
    fun tearDown() = FirstUses.resetForTest()

    @Test
    fun `the first read on an install handles every record Android still holds, in one report`() {
        val read = handle(thisMorning)

        assertTrue(read.firstRead)
        assertEquals(4, read.fresh.size)
        assertEquals(1, reports.size)
        val report = reports.single()
        assertEquals(listOf(104, 103, 102, 101), report.exits.map { it.exit.pid })
        assertEquals("process ended: the app was not responding (an ANR)", report.headline)
        assertEquals("Input dispatching timed out", report.message)
        assertEquals(ExitMarker(Instant.parse("2026-12-22T06:11:45Z").toEpochMilli(), setOf(104)), marker.load())
    }

    @Test
    fun `a later read handles only what ended after the marker`() {
        handle(thisMorning.take(2))
        reports.clear()

        val read = handle(thisMorning)

        assertFalse(read.firstRead)
        assertEquals(listOf(104, 103), read.fresh.map { it.pid })
        assertEquals(listOf(104, 103), reports.single().exits.map { it.exit.pid })
    }

    @Test
    fun `nothing new means no report and an unchanged marker`() {
        handle(thisMorning)
        val before = marker.load()
        reports.clear()

        val read = handle(thisMorning)

        assertTrue(read.fresh.isEmpty())
        assertTrue(reports.isEmpty())
        assertEquals(before, marker.load())
    }

    @Test
    fun `two processes that ended in the same millisecond are each handled once`() {
        val same = "2026-12-22T06:10:00Z"
        handle(listOf(exit(3, same, 201)))
        reports.clear()

        val read = handle(listOf(exit(3, same, 201), exit(3, same, 202)))

        assertEquals(listOf(202), read.fresh.map { it.pid })
        assertEquals(setOf(201, 202), marker.load()?.pids)
    }

    @Test
    fun `a Java crash is logged as already reported and a person's force stop or an update are not reported`() {
        val read = handle(
            listOf(
                exit(4, "2026-12-22T06:00:00Z", 1),
                exit(10, "2026-12-22T06:01:00Z", 2),
                exit(16, "2026-12-22T06:02:00Z", 3),
                exit(1, "2026-12-22T06:03:00Z", 4),
            ),
        )

        assertTrue(read.reported.isEmpty())
        assertTrue(reports.isEmpty())
        val lines = Breadcrumbs.snapshot().filter { it.tag == ProcessExits.TAG }.map { it.message }
        assertTrue(lines.any { "a Java crash" in it && "not reported a second time" in it })
        assertTrue(lines.any { "the person stopped it" in it && "logged and not reported" in it })
        assertTrue(lines.any { "the app was updated" in it })
        assertEquals(4L, marker.load()?.pids?.single()?.toLong())
    }

    @Test
    fun `the unexpected set is exactly the deaths a person would not expect`() {
        val unexpected = listOf(0, 2, 3, 5, 6, 7, 9, 12, 14, 99)
        val expected = listOf(1, 8, 10, 11, 15, 16)
        unexpected.forEach {
            assertEquals("reason $it", ExitHandling.REPORT, ExitReasons.handlingOf(exit(it, "2026-12-22T06:00:00Z", 1)))
        }
        expected.forEach {
            assertEquals(
                "reason $it",
                ExitHandling.LOG_ONLY,
                ExitReasons.handlingOf(exit(it, "2026-12-22T06:00:00Z", 1))
            )
        }
        assertEquals(ExitHandling.ALREADY_REPORTED, ExitReasons.handlingOf(exit(4, "2026-12-22T06:00:00Z", 1)))
    }

    @Test
    fun `another reason is reported while the person could notice it, and only logged when cached`() {
        assertEquals(ExitHandling.REPORT, ExitReasons.handlingOf(exit(13, "2026-12-22T06:00:00Z", 1, importance = 125)))
        assertEquals(ExitHandling.REPORT, ExitReasons.handlingOf(exit(13, "2026-12-22T06:00:00Z", 1, importance = 230)))
        assertEquals(
            ExitHandling.LOG_ONLY,
            ExitReasons.handlingOf(exit(13, "2026-12-22T06:00:00Z", 1, importance = 400))
        )
        assertTrue(ExitReasons.whyHandled(exit(13, "2026-12-22T06:00:00Z", 1, importance = 400)).contains("cached"))
    }

    @Test
    fun `a low-memory end is reported while the person could notice it`() {
        listOf(100, 125, 200, 230).forEach {
            assertEquals(
                "importance $it",
                ExitHandling.REPORT,
                ExitReasons.handlingOf(exit(3, "2026-12-22T06:00:00Z", 1, importance = it)),
            )
        }
        val read = handle(listOf(exit(3, "2026-12-22T06:08:18Z", 301, importance = 230)))
        assertEquals(1, reports.size)
        assertEquals(listOf(301), read.reported.map { it.pid })
    }

    @Test
    fun `a low-memory end of a cached or background process is logged, not reported`() {
        listOf(300, 400).forEach {
            assertEquals(
                "importance $it",
                ExitHandling.LOG_ONLY,
                ExitReasons.handlingOf(exit(3, "2026-12-22T06:00:00Z", 1, importance = it)),
            )
        }
        val cached = exit(3, "2026-12-22T06:08:18Z", 302, importance = 400)
        assertTrue(ExitReasons.whyHandled(cached).contains("cached in the background"))
        val read = handle(listOf(cached))
        assertEquals(0, reports.size)
        assertEquals(listOf(302), read.fresh.map { it.pid })
        assertTrue(read.reported.isEmpty())
        assertTrue(Breadcrumbs.snapshot().any { "logged and not reported" in it.message })
    }

    @Test
    fun `each line says the reason, what Android said, the importance, memory and the decision in words`() {
        handle(listOf(exit(3, "2026-12-22T06:08:18Z", 102, importance = 125, description = "low memory: kill")))

        val line = Breadcrumbs.snapshot().single { it.tag == ProcessExits.TAG && "ended because" in it.message }.message
        listOf(
            "ended at 2026-12-22T06:08:18Z (3 min 42 s before this read)",
            "pid 102",
            "process com.dewijones92.totum",
            "killed by Android's low-memory killer",
            "Android said: \"low memory: kill\"",
            "it was a foreground service",
            "pss=300MB rss=410MB",
            "sent as an exit report",
        ).forEach { assertTrue("$it in $line", it in line) }
        assertFalse("no enum names: $line", "LOW_MEMORY" in line || "REPORT" in line)
    }

    @Test
    fun `traces are read for the newest three reported ends only`() {
        val five = (1..5).map { exit(6, "2026-12-22T06:0$it:00Z", it) }

        handle(five)

        assertEquals(listOf(5, 4, 3), tracesAsked)
        val traces = reports.single().exits.map { it.trace }
        assertEquals("trace of 5", traces[0])
        assertTrue(traces[4].startsWith("not included"))
    }

    @Test
    fun `a report that could not be written leaves the marker so the next start tries again`() {
        val read = handle(thisMorning) { null }

        assertNull(read.reportName)
        assertNull(marker.load())
        assertTrue(Breadcrumbs.snapshot().any { "next start tries again" in it.message })
    }

    @Test
    fun `the state block carries per-item detail of the recent ends, not only a count`() {
        val exits = exits()
        exits.handle(thisMorning, readTrace = { null }, report = { "r.json" })

        val state = exits.diagnostics()
        val recent = state.getValue(ProcessExits.KEY_RECENT)
        assertTrue(recent, recent.startsWith("2026-12-22T06:11:45Z the app was not responding (an ANR)"))
        assertTrue(recent, "killed by Android's low-memory killer" in recent && "-> reported" in recent)
        assertTrue(recent, "on screen (foreground)" in recent)
        val last = state.getValue(ProcessExits.KEY_LAST_READ)
        assertTrue(last, "Android holds 4 record(s), 4 new" in last && "reported=4 in report r.json" in last)
        assertTrue(last, "the first read on this install" in last)
    }

    @Test
    fun `not reading says why in the state block and the log`() {
        val exits = exits()
        exits.notRead("a test run is driving this process")

        assertEquals("not read: a test run is driving this process", exits.diagnostics()[ProcessExits.KEY_LAST_READ])
    }

    @Test
    fun `the first read on a phone is proved in the next report`() {
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())

        handle(thisMorning)

        val proved = FirstUses.report().getValue("firstUses")
        assertTrue(proved, proved.startsWith("PROCESS_EXIT_READ at "))
        assertTrue(proved, "held=4 new=4 firstRead=true" in proved && "reported=4" in proved)
    }

    @Test
    fun `the marker survives a restart in its file and an unreadable one reads as none`() {
        val file = folder.root.resolve("exit-marker")
        FileExitMarker(file).save(ExitMarker(1_700, setOf(3, 1)))

        assertEquals(ExitMarker(1_700, setOf(1, 3)), FileExitMarker(file).load())
        assertEquals("1700;1,3", file.readText())
        file.writeText("not;a;marker")
        assertNull(FileExitMarker(file).load())
        assertNull(ExitMarker.parse("12;x"))
        assertNull(FileExitMarker(folder.root.resolve("absent")).load())
    }
}
