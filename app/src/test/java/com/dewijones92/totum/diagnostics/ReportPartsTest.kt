package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import kotlin.random.Random

/** The phone's own [ReportSink] sending in parts to a stand-in for the crash sink, over a link that misbehaves. */
class ReportPartsTest {
    @get:Rule val folder = TemporaryFolder()

    private val clock = TestClock()
    private val link = LinkStandIn(clock)
    private val pi = SinkStandIn(clock)
    private val server = MockWebServer()
    private val logged = mutableListOf<String>()
    private var sinkBefore: Diag.Sink? = null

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

    private fun partSent() = PartSentLog(File(folder.root, "part-sent.tsv"), clock::now)

    private fun phone(partSent: PartSentLog = partSent(), weak: Boolean = false) = ReportSink(
        client = OkHttpClient.Builder().addInterceptor(link).build(),
        endpoint = { server.url("/ingest").toString() },
        now = clock::now,
        partSent = partSent,
        weakLink = { weak },
        pause = clock::pause,
    )

    private fun state(kb: Int): ByteArray = ByteArrayOutputStream().also { out ->
        GZIPOutputStream(out).use { it.write(Random(SEED).nextBytes(kb * 1024)) }
    }.toByteArray()

    private suspend fun ReportSink.state(bytes: ByteArray, trip: Trip = Trip()) =
        postState(bytes, "state", REPORT_ID, key = "r1.json.state", savedAs = PartSentLog.STATE, trip = trip)

    private fun arrived(bytes: ByteArray) =
        assertEquals("the state is at the sink whole", bytes.toList(), pi.states[REPORT_ID])

    private val slices get() = pi.seen.filter { it.part != null }

    @Test
    fun `a small body is one plain post with no word about parts`() = runBlocking {
        val bytes = state(kb = 40)

        assertTrue(phone().state(bytes).accepted)

        assertEquals(listOf<String?>(null), pi.seen.map { it.part })
        arrived(bytes)
    }

    @Test
    fun `a big state on good wifi goes in three requests and never waits for its turn`() = runBlocking {
        val bytes = state(kb = 1_700)

        assertTrue(phone().state(bytes).accepted)

        assertEquals(3, pi.seen.size)
        assertEquals(emptyList<Long>(), clock.pauses)
        arrived(bytes)
    }

    @Test
    fun `parts shrink when a big one cannot get through, and nothing that arrived is sent again`() = runBlocking {
        val bytes = state(kb = 800)
        link.bytesPerSecond = 20_000
        link.fate = { _, size -> if (size > 100_000) Fate.CUT else Fate.ARRIVES }

        assertTrue(phone().state(bytes).accepted)

        arrived(bytes)
        assertEquals("every byte reached the sink once", bytes.size, slices.sumOf { it.bytes })
        assertTrue(slices.all { it.bytes <= 100_000 })
        assertTrue(logged.any { "in parts" in it && "part(s) landed" in it && "part sizes 256 KB, 128 KB" in it })
    }

    @Test
    fun `a dropped connection at any point still ends with the whole body, stored once`() = runBlocking {
        val bytes = state(kb = 700)
        for (at in 1..4) {
            for (how in listOf(Fate.CUT, Fate.REPLY_LOST)) {
                pi.forget()
                val first = List(at - 1) { Fate.ARRIVES } + how
                link.fates(*first.toTypedArray())

                val reply = phone(PartSentLog(file = null, now = clock::now)).state(bytes)

                assertTrue("request $at $how", reply.accepted)
                arrived(bytes)
                clock.pass(TEN_MINUTES)
            }
        }
    }

    @Test
    fun `after a lost reply the phone asks what the sink has, and goes on from there`() = runBlocking {
        val bytes = state(kb = 700)
        link.fates(Fate.REPLY_LOST)

        assertTrue(phone().state(bytes).accepted)

        arrived(bytes)
        assertEquals("the second request is an empty question", 0, slices[1].bytes)
        assertEquals(bytes.size, slices.sumOf { it.bytes })
    }

    @Test
    fun `without a lost reply it never asks, because a question costs a request too`() = runBlocking {
        phone().state(state(kb = 700))

        assertTrue(slices.none { it.bytes == 0 })
    }

    @Test
    fun `a restart goes on from what the sink holds`() = runBlocking {
        val bytes = state(kb = 700)
        link.fates(Fate.ARRIVES, Fate.CUT)
        val before = phone(partSent()).state(bytes, Trip(online = { false }))
        assertNull(before.code)
        assertTrue("bytes were moved forward", before.moved)
        val sentBefore = slices.sumOf { it.bytes }
        assertEquals(sentBefore.toLong(), requireNotNull(partSent().of(PartSentLog.STATE)).have)

        val after = phone(partSent()).state(bytes)

        assertTrue(after.accepted)
        arrived(bytes)
        assertEquals("nothing went twice", bytes.size, slices.sumOf { it.bytes })
        assertTrue(logged.any { "went on from $sentBefore" in it })
        assertFalse(requireNotNull(partSent().of(PartSentLog.STATE)).unfinished)
    }

    @Test
    fun `a sink from before parts gets the body whole, and is not offered parts again for an hour`() = runBlocking {
        pi.takesParts = false
        val bytes = state(kb = 600)
        val phone = phone()

        val reply = phone.state(bytes)

        assertTrue(reply.accepted)
        arrived(bytes)
        assertEquals(listOf(true, false), pi.seen.map { it.part != null })

        phone.postState(bytes, "state", "20261224T120000-00000002")
        assertEquals("straight to a whole post", 3, pi.seen.size)
        assertNull(pi.seen.last().part)

        clock.pass(61 * 60_000L)
        phone.postState(bytes, "state", "20261224T120000-00000003")
        assertNotNull(pi.seen[3].part)
    }

    @Test
    fun `an old sink's refusal of a slice never sets a report aside`() = runBlocking {
        pi.takesParts = false
        val report = report(kb = 800)

        val reply = phone().postReport(report, "report", key = "r1.json")

        assertTrue(reply.accepted)
        assertFalse(reply.refusesThisReport)
        assertEquals(report, pi.reports["r1.json"])
        assertTrue("the gzip path was not taken for a missing one", pi.seen.none { it.path == SinkStandIn.PLAIN })
    }

    @Test
    fun `a report in parts hands back the sink's own reply, report id included`() = runBlocking {
        val report = report(kb = 800)

        val reply = phone().postReport(report, "report", key = "r1.json")

        assertTrue(reply.takenByTheGzipPath())
        assertEquals(report, pi.reports["r1.json"])
        assertTrue(slices.size > 1)
    }

    @Test
    fun `dozens of small parts keep inside what nginx allows one phone`() = runBlocking {
        val bytes = state(kb = 500)
        link.bytesPerSecond = 3_000
        link.fate = { _, size -> if (size > 20_000) Fate.CUT else Fate.ARRIVES }

        assertTrue(phone(weak = true).state(bytes).accepted)

        arrived(bytes)
        assertTrue("many parts were needed: ${slices.size}", slices.size > 25)
        assertEquals("nginx never had to turn one away", 0, pi.turnedAway)
    }

    @Test
    fun `parts that take no time at all are paced too`() = runBlocking {
        val bytes = state(kb = 400)
        link.bytesPerSecond = 100_000_000
        link.fate = { _, size -> if (size > 20_000) Fate.CUT else Fate.ARRIVES }

        assertTrue(phone(weak = true).state(bytes).accepted)

        arrived(bytes)
        assertEquals(0, pi.turnedAway)
        assertTrue(clock.pauses.isNotEmpty())
    }

    @Test
    fun `a bare 503 is waited out and the same part goes again at the same size`() = runBlocking {
        val bytes = state(kb = 700)
        pi.turnAwayNext = 3

        assertTrue(phone().state(bytes).accepted)

        arrived(bytes)
        assertEquals(1, slices.take(4).map { it.part to it.bytes }.toSet().size)
        assertEquals(3, clock.pauses.count { it == PartAnswer.WAIT_MS })
        assertTrue(logged.any { "3 told to wait" in it && "0 failed" in it })
    }

    @Test
    fun `a sink that only ever says 503 ends the try with nothing given up`() = runBlocking {
        pi.turnAwayNext = 1_000

        val reply = phone().state(state(kb = 700))

        assertEquals(503, reply.code)
        assertTrue(reply.retryable)
        assertFalse(reply.moved)
        assertTrue("it is not taken for a sink without parts", pi.seen.all { it.part != null })
    }

    @Test
    fun `a body whose hash is wrong at the sink starts again and arrives`() = runBlocking {
        val bytes = state(kb = 700)
        pi.spoilNext = 1

        assertTrue(phone().state(bytes).accepted)

        arrived(bytes)
    }

    @Test
    fun `a body that is spoilt every time goes whole instead`() = runBlocking {
        val bytes = state(kb = 700)
        pi.spoilNext = 100

        assertTrue(phone().state(bytes).accepted)

        arrived(bytes)
        assertNull(pi.seen.last().part)
    }

    @Test
    fun `a 401 to a part is about signing in, not about parts`() = runBlocking {
        pi.signedOut = true

        val reply = phone().state(state(kb = 700))

        assertEquals(401, reply.code)
        assertEquals(1, pi.seen.size)
    }

    @Test
    fun `one post that a bad link cuts goes on in parts in the same try`() = runBlocking {
        val bytes = state(kb = 60)
        link.fate = { _, size -> if (size > 20_000) Fate.CUT else Fate.ARRIVES }

        assertTrue(phone().state(bytes).accepted)

        arrived(bytes)
    }

    @Test
    fun `a weak link starts with small parts`() = runBlocking {
        phone(weak = true).state(state(kb = 700))

        assertEquals(PartSizer.WEAK_START, slices.first().bytes)
    }

    @Test
    fun `an upload stops when its time is up, and no call is allowed longer than what is left`() = runBlocking {
        val bytes = state(kb = 700)
        link.bytesPerSecond = 2_000
        val until = clock.now() + 90_000
        val trip = Trip(leftMs = { until - clock.now() })

        val reply = phone(weak = true).state(bytes, trip)

        assertFalse(reply.accepted)
        assertTrue("it ended in time, ${until - clock.now()} ms to spare", clock.now() <= until)
        assertTrue(logged.any { "no time left" in it })
    }

    @Test
    fun `with no time to speak of nothing is started`() = runBlocking {
        phone().state(state(kb = 700), Trip(leftMs = { 3_000 }))

        assertEquals(0, pi.seen.size)
    }

    private fun report(kb: Int): String {
        val noise = Random(SEED).nextBytes(kb * 512).joinToString("") { "%02x".format(it) }
        return """{"kind":"diagnostics","note":"$noise"}"""
    }

    private companion object {
        const val SEED = 7
        const val REPORT_ID = "20261224T120000-00000001"
        const val TEN_MINUTES = 600_000L
    }
}
