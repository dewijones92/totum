package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPOutputStream
import kotlin.random.Random

/**
 * End to end on the phone's side: the real uploader, sink code, saved state and part record, over a link that drops,
 * against a stand-in that behaves like the crash sink behind the Pi's nginx.
 */
class ReportsGetThroughABadLinkTest {
    @get:Rule val folder = TemporaryFolder()

    private val clock = TestClock()
    private val link = LinkStandIn(clock)
    private val pi = SinkStandIn(clock)
    private val server = MockWebServer()
    private val onPhone = CopyOnWriteArrayList<File>()
    private val logged = CopyOnWriteArrayList<String>()
    private val announced = CopyOnWriteArrayList<Int>()
    private val scheduled = CopyOnWriteArrayList<Boolean>()
    private var sinkBefore: Diag.Sink? = null
    private var dumps = 0
    private val dump = ByteArrayOutputStream().also { out ->
        GZIPOutputStream(out).use { it.write(Random(1).nextBytes(DUMP_BYTES)) }
    }.toByteArray()

    @Before fun start() {
        server.dispatcher = pi
        server.start()
        HomeServerAuth.use({ "totum.home.test" }, { "device-token" }, { server.hostName })
        sinkBefore = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "diagnostics") logged += message }
    }

    @After fun stop() {
        server.close()
        HomeServerAuth.use({ null }, { "" })
        sinkBefore?.let { Diag.sink = it }
    }

    /** A new one is what a restart leaves: nothing but the files. */
    private fun phone() = DiagnosticsUploader(
        pending = { onPhone.filter(File::exists) },
        client = OkHttpClient.Builder().addInterceptor(link).build(),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        endpoint = { server.url("/ingest").toString() },
        onAnEmulator = { false },
        underInstrumentation = { false },
        signedIn = { true },
        dump = {
            dumps++
            dump
        },
        stateCacheFile = File(folder.root, DiagnosticsStore.STATE_CACHE_NAME),
        scheduler = object : ReportRetryScheduler {
            override fun schedule(
                reason: String,
                delayMs: Long,
                replaceWaiting: Boolean,
                settleBeforeReturning: Boolean,
            ) {
                scheduled += replaceWaiting
            }
        },
        now = clock::now,
        announceDelivery = { announced += it },
        partSentFile = File(folder.root, DiagnosticsStore.PART_SENT_NAME),
        pause = clock::pause,
    )

    private fun report(name: String, kind: String = "diagnostics", kb: Int = 1): File {
        // In words, because one long run would look like a key and be taken out on its way.
        val noise = Random(name.hashCode()).nextBytes(kb * 512).joinToString("") { "%02x".format(it) }
            .chunked(16).joinToString("") { it.dropLast(1) + " " }
        return folder.newFile("$name.json").also {
            it.writeText("""{"kind":"$kind","note":"$noise"}""")
            onPhone += it
        }
    }

    @Test
    fun `a report and its state arrive whole over a link that keeps dropping and a phone that keeps restarting`() =
        runBlocking {
            val report = report("1000-a", kb = 300)
            val text = report.readText()
            link.bytesPerSecond = 15_000
            val luck = Random(3)
            link.fate = { _, bytes ->
                when {
                    bytes > 90_000 -> Fate.CUT
                    luck.nextInt(4) == 0 -> Fate.CUT
                    luck.nextInt(6) == 0 -> Fate.REPLY_LOST
                    else -> Fate.ARRIVES
                }
            }

            var passes = 0
            while (onPhone.any(File::exists) && passes < 40) {
                val began = clock.now()
                phone().drain(DrainTrigger.BACKGROUND)
                assertTrue("a pass ends inside WorkManager's ten minutes", clock.now() - began < 10 * 60_000)
                clock.pass(BackgroundDrain.FIRST_WAIT_MS)
                passes++
            }

            assertFalse("still waiting after $passes passes", report.exists())
            assertEquals(mapOf("1000-a.json" to text), pi.reports)
            assertEquals(listOf(dump.toList()), pi.states.values.toList())
            assertEquals("the saved state was never built again", 1, dumps)
            assertEquals("told once that it arrived", listOf(1), announced)
        }

    @Test
    fun `a pass stops in time, keeps what it moved, and the next one goes on from there`() = runBlocking {
        val report = report("1000-a")
        link.bytesPerSecond = 1_500
        val phone = phone()
        val began = clock.now()

        val first = phone.drain(DrainTrigger.BACKGROUND)

        assertTrue(clock.now() - began <= DiagnosticsUploader.DEFAULT_PASS_BUDGET_MS)
        assertTrue(report.exists())
        assertTrue(first.progressed)
        assertEquals(DrainVerdict.RETRY_AFRESH, BackgroundDrain.verdictOf(first))
        assertEquals(WaitReason.PART_SENT, first.outcome.why)
        val waiting = phone.waiting.value
        assertEquals(1, waiting.statesOnly)
        assertEquals(0, waiting.reports)
        assertTrue("${waiting.percentSent}", requireNotNull(waiting.percentSent) in 1..99)
        assertTrue(phone.diagnostics().getValue("reports.partSent").startsWith("state: "))

        link.bytesPerSecond = 5_000_000
        val before = pi.seen.sumOf { it.bytes }
        phone().drain(DrainTrigger.BACKGROUND)

        assertFalse(report.exists())
        assertTrue("only the rest went", pi.seen.sumOf { it.bytes } - before < dump.size)
        assertEquals(listOf(dump.toList()), pi.states.values.toList())
    }

    @Test
    fun `the person is told as soon as their report is accepted, before the state has gone`() = runBlocking {
        val report = report("1000-a")
        val told = mutableListOf<Pair<UploadOutcome, Int>>()

        phone().drain(DrainTrigger.TAP) { told += it to pi.states.size }

        assertEquals(1, told.size)
        assertEquals(ReportFate.Sent, told.single().first.fate())
        assertEquals("no state was there yet", 0, told.single().second)
        assertEquals(1, pi.states.size)
        assertFalse(report.exists())
    }

    @Test
    fun `a tap hears about its own report and not about the state it still owes`() = runBlocking {
        val report = report("1000-a")
        val fate = CompletableDeferred<ReportFate>()
        link.fate = { _, bytes -> if (bytes > 5_000) Fate.CUT else Fate.ARRIVES }

        phone().sendDiagnosticsNow(report) { fate.complete(it.fate()) }

        assertEquals(ReportFate.Sent, withTimeout(REAL_WAIT_MS) { fate.await() })
    }

    @Test
    fun `a report written while a state is being sent goes ahead of it, between two parts`() = runBlocking {
        report("1000-a")
        link.bytesPerSecond = 20_000
        link.fate = { number, _ ->
            if (number == 3) report("2000-b", kind = "non-fatal")
            Fate.ARRIVES
        }

        phone().drain(DrainTrigger.BACKGROUND)

        val newReport = pi.seen.indexOfFirst { it.report == "2000-b.json" }
        val lastPart = pi.seen.indexOfLast { it.path == SinkStandIn.STATE }
        assertTrue("report at $newReport, the state's last part at $lastPart", newReport in 1 until lastPart)
        assertEquals(setOf("1000-a.json", "2000-b.json"), pi.reports.keys)
        assertEquals(1, pi.states.size)
        assertTrue(onPhone.none(File::exists))
        assertTrue(logged.any { "go ahead of the state being sent" in it })
    }

    @Test
    fun `a tap during a slow state is answered without waiting for the state`() = runBlocking {
        report("1000-a")
        link.bytesPerSecond = 20_000
        val phone = phone()
        val fate = CompletableDeferred<ReportFate>()
        link.fate = { number, _ ->
            if (number == 3) phone.sendDiagnosticsNow(report("2000-b")) { fate.complete(it.fate()) }
            Fate.ARRIVES
        }

        phone.drain(DrainTrigger.BACKGROUND)

        assertEquals(ReportFate.Sent, withTimeout(REAL_WAIT_MS) { fate.await() })
    }

    @Test
    fun `a report its sender was told will retry is announced when another pass delivers it`() = runBlocking {
        report("1000-a")
        link.bytesPerSecond = 20_000
        val phone = phone()
        val fate = CompletableDeferred<ReportFate>()
        link.fate = { number, _ ->
            when {
                number == 3 -> {
                    phone.sendDiagnosticsNow(report("2000-b")) { fate.complete(it.fate()) }
                    runBlocking { withTimeout(REAL_WAIT_MS) { fate.await() } }
                    Fate.ARRIVES
                }
                number > 3 && !fate.isCompleted -> Fate.CUT
                else -> Fate.ARRIVES
            }
        }

        phone.drain(DrainTrigger.BACKGROUND)

        assertTrue("${fate.await()}", fate.await() is ReportFate.WillRetry)
        assertTrue("2000-b.json" in pi.reports.keys)
        assertEquals("one notice for each report", listOf(1, 1), announced.toList())
    }

    @Test
    fun `a report its sender was told will retry is announced when it goes with a tap on another`() = runBlocking {
        val phone = phone()
        val first = CompletableDeferred<ReportFate>()
        link.fate = { _, _ -> Fate.CUT }
        phone.sendDiagnosticsNow(report("1000-a")) { first.complete(it.fate()) }
        val toldFirst = withTimeout(REAL_WAIT_MS) { first.await() }
        assertTrue("$toldFirst", toldFirst is ReportFate.WillRetry)

        val second = CompletableDeferred<ReportFate>()
        link.fate = { _, _ -> Fate.ARRIVES }
        phone.sendDiagnosticsNow(report("2000-b")) { second.complete(it.fate()) }

        assertEquals(ReportFate.Sent, withTimeout(REAL_WAIT_MS) { second.await() })
        withTimeout(REAL_WAIT_MS) { while (onPhone.any(File::exists)) delay(POLL_MS) }
        assertEquals("a notice for the first only", listOf(1), announced.toList())
    }

    @Test
    fun `an old Pi gets everything whole from a phone that knows about parts`() = runBlocking {
        pi.takesParts = false
        val report = report("1000-a", kb = 800)
        val text = report.readText()

        phone().drain(DrainTrigger.BACKGROUND)

        assertFalse(report.exists())
        assertEquals(text, pi.reports["1000-a.json"])
        assertEquals(1, pi.states.size)
        assertFalse(File(folder.root, "${DiagnosticsStore.REFUSED_DIR}/1000-a.json").exists())
    }

    @Test
    fun `two reports that share a dump send its bytes once`() = runBlocking {
        report("1000-a")
        report("2000-b")

        phone().drain(DrainTrigger.BACKGROUND)

        assertTrue(onPhone.none(File::exists))
        assertEquals(2, pi.states.size)
        assertEquals(dump.size, pi.seen.filter { it.path == SinkStandIn.STATE }.sumOf { it.bytes })
    }

    @Test
    fun `a pass that moved something asks for the next one afresh`() = runBlocking {
        report("1000-a")
        link.bytesPerSecond = 1_500

        phone().drain(DrainTrigger.LAUNCH)

        assertEquals(listOf(true), scheduled.toList())
        assertNotNull(logged.firstOrNull { "bytes moved forward=true" in it })
    }

    private companion object {
        const val DUMP_BYTES = 1_200_000
        const val REAL_WAIT_MS = 10_000L
        const val POLL_MS = 10L
    }
}
