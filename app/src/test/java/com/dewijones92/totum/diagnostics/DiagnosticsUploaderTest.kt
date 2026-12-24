package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.ReportRedactor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.GZIPInputStream

@Suppress("LargeClass")
class DiagnosticsUploaderTest {
    private val server = MockWebServer()

    @get:Rule val folder = TemporaryFolder()

    private val dumpBytes = byteArrayOf(0x1f, 0x8b.toByte(), 1, 2, 3)
    private var dumpAsked = 0
    private val logged = mutableListOf<String>()
    private var sinkBefore: Diag.Sink? = null
    private val scheduled = mutableListOf<Scheduled>()
    private val announced = mutableListOf<Int>()
    private val wentWithout = mutableListOf<String>()

    private data class Scheduled(
        val reason: String,
        val delayMs: Long,
        val replaceWaiting: Boolean,
        val settle: Boolean = false,
    )

    private val scheduler = object : ReportRetryScheduler {
        override fun schedule(reason: String, delayMs: Long, replaceWaiting: Boolean, settleBeforeReturning: Boolean) {
            scheduled += Scheduled(reason, delayMs, replaceWaiting, settleBeforeReturning)
        }
    }

    @Before fun start() {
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

    private fun report(kind: String, note: String = "probe"): File = folder.newFile("${System.nanoTime()}.json").also {
        it.writeText("""{"kind":"$kind","note":"$note"}""")
    }

    private fun acceptReport(id: String? = REPORT_ID) = server.enqueue(
        MockResponse.Builder().code(202).body(if (id == null) "" else """{"id":"$id"}""").build(),
    )

    private fun answer(code: Int) = server.enqueue(MockResponse.Builder().code(code).build())

    private fun lostReply() = server.enqueue(
        MockResponse.Builder().code(202).body("""{"id":"$REPORT_ID"}""").headersDelay(3, TimeUnit.SECONDS).build(),
    )

    private fun oldSink(replyId: String? = REPORT_ID) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/ingest/gz" -> MockResponse.Builder().code(404).build()
                "/ingest" -> MockResponse.Builder().code(202)
                    .body(if (replyId == null) "" else """{"id":"$replyId"}""").build()
                else -> MockResponse.Builder().code(202).build()
            }
        }
    }

    private fun receipt(file: File) = ReportReceipt(file).read()

    private fun next(): RecordedRequest = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)) {
        "the phone sent fewer requests than the test expected"
    }

    private fun requests(count: Int): List<RecordedRequest> = List(count) { next() }

    private fun RecordedRequest.unzipped(): String =
        GZIPInputStream(requireNotNull(body).toByteArray().inputStream()).bufferedReader().use { it.readText() }

    private fun uploader(
        files: List<File>,
        signedIn: Boolean = true,
        sendToHome: Boolean = true,
        underInstrumentation: Boolean = false,
        stateLimitBytes: Long = 31L * 1024 * 1024,
        hasNetwork: () -> Boolean = { true },
        stateCacheFile: File? = null,
        now: () -> Long = System::currentTimeMillis,
        passBudgetMs: Long = 60_000,
        sendBudget: SendBudget = SendBudget.DEFAULT,
        unfinishedBuildFor: () -> List<String> = { emptyList() },
        redactor: () -> ReportRedactor = {
            ReportRedactor(listOf("made-up-home-token"), listOf("home.test"), keepIdentifiers = true)
        },
        dump: suspend (BuildFor) -> ByteArray? = {
            dumpAsked++
            dumpBytes
        },
    ) = DiagnosticsUploader(
        pending = { files.filter(File::exists) },
        client = OkHttpClient(),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        endpoint = { server.url("/ingest").toString() },
        onAnEmulator = { false },
        underInstrumentation = { underInstrumentation },
        signedIn = { signedIn },
        sendToHome = { sendToHome },
        dump = dump,
        unfinishedBuildFor = unfinishedBuildFor,
        wentWithoutState = { wentWithout += it },
        stateLimitBytes = stateLimitBytes,
        hasNetwork = hasNetwork,
        stateCacheFile = stateCacheFile,
        scheduler = scheduler,
        now = now,
        passBudgetMs = passBudgetMs,
        sendBudget = sendBudget,
        announceDelivery = { announced += it },
        redactor = redactor,
    )

    private val quickTimeouts = SendBudget { Duration.ofMillis(400) }

    @Test
    fun `a signed-in phone sends the report, then its state linked to that report, and keeps nothing`() =
        runBlocking {
            acceptReport()
            answer(202)
            val file = report("diagnostics")
            val name = file.name

            val outcome = uploader(listOf(file)).upload(becauseSomeoneAsked = false)

            assertFalse(file.exists())
            assertNull(receipt(file))
            assertEquals(UploadOutcome(sent = 1, kept = 0), outcome)
            val (first, second) = requests(2)
            assertEquals("/ingest/gz", first.url.encodedPath)
            assertEquals("""{"kind":"diagnostics","note":"probe"}""", first.unzipped())
            assertEquals(name, first.headers[ReportSink.REPORT_KEY_HEADER])
            assertEquals("/ingest/state", second.url.encodedPath)
            assertEquals("$name.state", second.headers[ReportSink.REPORT_KEY_HEADER])
            assertEquals(REPORT_ID, second.headers[ReportSink.REPORT_ID_HEADER])
            assertEquals("device-token", second.headers[HomeServerAuth.HEADER])
            assertEquals(dumpBytes.toList(), second.body?.toByteArray()?.toList())
            assertEquals("application/gzip", second.headers["Content-Type"])
        }

    @Test
    fun `two sends started together post a waiting report once`() = runBlocking {
        server.enqueue(
            MockResponse.Builder().code(202).body("""{"id":"$REPORT_ID"}""")
                .headersDelay(300, TimeUnit.MILLISECONDS).build(),
        )
        answer(202)
        val file = report("diagnostics")
        val uploader = uploader(listOf(file))

        val both = listOf(
            async(Dispatchers.Default) { uploader.upload(becauseSomeoneAsked = true) },
            async(Dispatchers.Default) { uploader.upload(becauseSomeoneAsked = true) },
        ).awaitAll()

        assertEquals(2, server.requestCount)
        assertEquals(1, both.sumOf { it.sent })
        assertFalse(file.exists())
    }

    @Test
    fun `with the setting off nothing is posted automatically, and the report waits on the phone`() = runBlocking {
        val file = report("crash")

        uploader(listOf(file), sendToHome = false).upload(becauseSomeoneAsked = false)

        assertEquals(0, server.requestCount)
        assertTrue(file.exists())
        assertEquals(0, dumpAsked)
    }

    @Test
    fun `with the setting off a person who taps send to my Pi still sends`() = runBlocking {
        acceptReport()
        answer(202)
        val file = report("crash")

        uploader(listOf(file), sendToHome = false).upload(becauseSomeoneAsked = true)

        assertFalse(file.exists())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a phone that is not signed in sends nothing, state included`() = runBlocking {
        val file = report("diagnostics")

        uploader(listOf(file), signedIn = false).upload(becauseSomeoneAsked = true)

        assertEquals(0, server.requestCount)
        assertTrue(file.exists())
        assertEquals(0, dumpAsked)
    }

    @Test
    fun `a test run sends nothing`() = runBlocking {
        val file = report("diagnostics")

        uploader(listOf(file), underInstrumentation = true).upload(becauseSomeoneAsked = true)

        assertEquals(0, server.requestCount)
        assertTrue(file.exists())
    }

    @Test
    fun `a handled non-fatal report goes without a state dump`() = runBlocking {
        acceptReport()
        val file = report("non-fatal")

        val outcome = uploader(listOf(file)).upload(becauseSomeoneAsked = false)

        assertEquals(1, server.requestCount)
        assertEquals(0, dumpAsked)
        assertFalse(file.exists())
        assertNull(receipt(file))
        assertEquals(UploadOutcome(sent = 1, kept = 0), outcome)
    }

    @Test
    fun `a state that fails keeps the report and its receipt pending together`() = runBlocking {
        acceptReport()
        answer(503)
        val file = report("diagnostics")

        val outcome = uploader(listOf(file)).upload(becauseSomeoneAsked = false)

        assertTrue(file.exists())
        assertEquals(Receipt(REPORT_ID, stateAttempts = 0), receipt(file))
        assertEquals(UploadOutcome(sent = 0, kept = 1, why = WaitReason.PI_ERROR), outcome)
        assertTrue(logged.any { "HTTP 503" in it && REPORT_ID in it && "kept pending" in it })
    }

    @Test
    fun `the next run sends only the state, linked to the same report, and the report is not posted again`() =
        runBlocking {
            acceptReport()
            answer(503)
            val file = report("diagnostics")
            uploader(listOf(file)).upload(becauseSomeoneAsked = false)
            requests(2)
            answer(202)

            val outcome = uploader(listOf(file)).upload(becauseSomeoneAsked = false)

            assertEquals(1, server.requestCount - 2)
            val retried = next()
            assertEquals("/ingest/state", retried.url.encodedPath)
            assertEquals(REPORT_ID, retried.headers[ReportSink.REPORT_ID_HEADER])
            assertFalse(file.exists())
            assertNull(receipt(file))
            assertEquals(UploadOutcome(sent = 1, kept = 0), outcome)
        }

    @Test
    fun `nothing is sent twice once the state has landed`() = runBlocking {
        acceptReport()
        answer(202)
        val file = report("crash")
        val phone = uploader(listOf(file))
        phone.upload(becauseSomeoneAsked = false)

        phone.upload(becauseSomeoneAsked = false)
        phone.upload(becauseSomeoneAsked = true)

        assertEquals(2, server.requestCount)
        assertEquals(1, dumpAsked)
    }

    @Test
    fun `a dump that cannot be gathered keeps the report pending, then the state goes alone`() = runBlocking {
        acceptReport()
        val file = report("diagnostics")

        uploader(listOf(file), dump = { error("the database is closed") }).upload(becauseSomeoneAsked = false)

        assertTrue(file.exists())
        assertEquals(1, server.requestCount)
        assertEquals(Receipt(REPORT_ID, stateAttempts = 1), receipt(file))
        answer(202)

        uploader(listOf(file)).upload(becauseSomeoneAsked = false)

        assertEquals(2, server.requestCount)
        assertFalse(file.exists())
    }

    @Test
    fun `a phone that ran out of memory gathering the state says so, not that it waits for signal`() = runBlocking {
        acceptReport()
        val file = report("diagnostics")

        val outcome = uploader(
            listOf(file),
            dump = { throw OutOfMemoryError("Failed to allocate a 41029184 byte allocation") },
        ).upload(becauseSomeoneAsked = true)

        assertEquals(WaitReason.OUT_OF_MEMORY, outcome.why)
        val said = logged.filter { "waiting because" in it }
        assertTrue(logged.toString(), said.any { "ran out of memory" in it })
        assertTrue(logged.toString(), logged.none { "signal" in it && "retry queued" in it })
    }

    @Test
    fun `a phone low on memory keeps the state owed for as long as it takes, and asks once a pass`() = runBlocking {
        val files = listOf(report("diagnostics"), report("crash"))
        files.forEach { ReportReceipt(it).write(Receipt(REPORT_ID, stateAttempts = 0)) }
        var asked = 0
        val low: suspend (BuildFor) -> ByteArray? = {
            asked++
            throw MemoryIsLow("Android says so")
        }

        repeat(DiagnosticsUploader.MAX_STATE_ATTEMPTS + 1) {
            val outcome = uploader(files, dump = low).upload(becauseSomeoneAsked = false)
            assertEquals(UploadOutcome(sent = 0, kept = 2, why = WaitReason.LOW_MEMORY), outcome)
        }

        assertEquals(DiagnosticsUploader.MAX_STATE_ATTEMPTS + 1, asked)
        assertEquals(List(2) { Receipt(REPORT_ID, stateAttempts = 0) }, files.map(::receipt))
        repeat(2) { answer(202) }
        assertEquals(2, uploader(files).upload(becauseSomeoneAsked = false).sent)
    }

    @Test
    fun `details that wait for memory are never given as a reason that a report waits`() = runBlocking {
        acceptReport()
        val phone = uploader(listOf(report("diagnostics")), dump = { throw MemoryIsLow("a full phone") })

        phone.upload(becauseSomeoneAsked = true)

        val waiting = phone.waiting.value
        assertEquals(0 to 1, waiting.reports to waiting.statesOnly)
        assertNull(waiting.why)
        assertEquals(WaitReason.LOW_MEMORY, waiting.detailsWhy)
        assertFalse(waiting.sendingNow)
    }

    @Test
    fun `a person's own report gets its state before a newer crash, and is asked for as a person's`() = runBlocking {
        val files = listOf(report("diagnostics"), report("crash"))
        files.forEach { ReportReceipt(it).write(Receipt(REPORT_ID, stateAttempts = 0)) }
        val askedFor = mutableListOf<BuildFor>()

        uploader(files, dump = {
            askedFor += it
            error("not now")
        }).upload(becauseSomeoneAsked = false)

        assertEquals(listOf(BuildFor.A_PERSONS_REPORT, BuildFor.THE_BACKGROUND), askedFor)
    }

    @Test
    fun `a build that grew too big uses up an attempt, a phone with no room does not`() = runBlocking {
        val file = report("diagnostics")
        ReportReceipt(file).write(Receipt(REPORT_ID, stateAttempts = 0))

        uploader(listOf(file), dump = { throw MemoryIsLow("") }).upload(becauseSomeoneAsked = false)
        assertEquals(0, receipt(file)?.stateAttempts)

        uploader(listOf(file), dump = { throw BuildGrewTooBig("756 MB") }).upload(becauseSomeoneAsked = false)
        assertEquals(1, receipt(file)?.stateAttempts)
    }

    private fun appStarts(notes: File, failing: Boolean = false): Pair<StateBuildJournal, DiagnosticsUploader> {
        val journal = StateBuildJournal(notes)
        val uploader = uploader(
            folder.root.listFiles { file -> file.extension == "json" }.orEmpty().toList(),
            unfinishedBuildFor = journal::takeUnfinished,
            dump = {
                dumpAsked++
                if (failing) error("the database is closed") else dumpBytes
            },
        )
        return journal to uploader
    }

    @Test
    fun `after two builds the app did not live through a report goes without its state, and no third is tried`() =
        runBlocking {
            val file = report("crash")
            val notes = File(folder.root, DiagnosticsStore.STATE_BUILDS_NAME)
            ReportReceipt(file).write(Receipt(REPORT_ID, stateAttempts = 0))
            StateBuildJournal(notes).begin(listOf(file.name), "")
            val (secondRun, uploader) = appStarts(notes, failing = true)
            uploader.upload(becauseSomeoneAsked = false)
            assertEquals(Receipt(REPORT_ID, stateAttempts = 4), receipt(file))
            ReportReceipt(file).write(Receipt(REPORT_ID, stateAttempts = 3))
            secondRun.begin(listOf(file.name), "")
            dumpAsked = 0

            val outcome = appStarts(notes).second.upload(becauseSomeoneAsked = false)

            assertEquals(UploadOutcome(sent = 1, kept = 0), outcome)
            assertEquals(0, dumpAsked)
            assertEquals(0, server.requestCount)
            assertFalse(file.exists())
            assertEquals(listOf(file.name), wentWithout)
        }

    @Test
    fun `failed gathers and one the app did not live through share the same five attempts`() = runBlocking {
        val file = report("crash")
        ReportReceipt(file).write(Receipt(REPORT_ID, stateAttempts = 1))

        val outcome = uploader(
            listOf(file),
            unfinishedBuildFor = { listOf(file.name) },
            dump = { error("the database is closed") },
        ).upload(becauseSomeoneAsked = false)

        assertEquals(1, outcome.sent)
        assertFalse(file.exists())
        assertEquals(listOf(file.name), wentWithout)
    }

    @Test
    fun `a state already saved is sent even when every attempt to gather one is used up`() = runBlocking {
        val saved = File(folder.root, "state-cache.gz").apply { writeBytes(dumpBytes) }
        val file = report("crash")
        ReportReceipt(file).write(Receipt(REPORT_ID, stateAttempts = 6))
        answer(202)

        uploader(listOf(file), stateCacheFile = saved).upload(becauseSomeoneAsked = false)

        assertEquals(dumpBytes.toList(), next().body?.toByteArray()?.toList())
        assertEquals(emptyList<String>(), wentWithout)
    }

    @Test
    fun `a state that is finished after its pass was stopped is saved, and the next pass sends it`() = runBlocking {
        val saved = File(folder.root, "state-cache.gz")
        val file = report("diagnostics")
        ReportReceipt(file).write(Receipt(REPORT_ID, stateAttempts = 0))
        val begun = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val uploader = uploader(
            listOf(file),
            stateCacheFile = saved,
            dump = {
                dumpAsked++
                begun.complete(Unit)
                finish.await()
                dumpBytes
            },
        )
        val pass = launch(Dispatchers.Default) { uploader.drain(DrainTrigger.BACKGROUND) }
        begun.await()
        pass.cancelAndJoin()
        assertEquals(Receipt(REPORT_ID, stateAttempts = 0), receipt(file))
        answer(202)
        val nextPass = async(Dispatchers.Default) { uploader.drain(DrainTrigger.BACKGROUND) }
        finish.complete(Unit)

        assertEquals(1, nextPass.await().outcome.sent)
        assertEquals(1, dumpAsked)
        assertEquals(dumpBytes.toList(), next().body?.toByteArray()?.toList())
    }

    @Test
    fun `a dump that fails for another reason is not called out of memory`() = runBlocking {
        acceptReport()
        val file = report("diagnostics")

        val outcome = uploader(listOf(file), dump = { error("the database is closed") })
            .upload(becauseSomeoneAsked = true)

        assertEquals(WaitReason.STATE_NOT_GATHERED, outcome.why)
    }

    @Test
    fun `a report the Pi never answers waits because of the Pi, not the signal`() = runBlocking {
        server.close()
        val file = report("diagnostics")

        val outcome = uploader(listOf(file)).upload(becauseSomeoneAsked = true)

        assertEquals(WaitReason.PI_NO_REPLY, outcome.why)
    }

    @Test
    fun `a report the Pi answers with an error waits because of the Pi's error`() = runBlocking {
        answer(503)
        val file = report("diagnostics")

        val outcome = uploader(listOf(file)).upload(becauseSomeoneAsked = true)

        assertEquals(WaitReason.PI_ERROR, outcome.why)
    }

    @Test
    fun `no network is the only reason that says it is waiting for the network`() = runBlocking {
        val file = report("diagnostics")

        val outcome = uploader(listOf(file), hasNetwork = { false }).upload(becauseSomeoneAsked = false)

        assertEquals(WaitReason.NO_NETWORK, outcome.why)
    }

    @Test
    fun `every report goes before any state, newest first, and a person's state before the others`() = runBlocking {
        val oldest = report("crash", note = "oldest")
        ReportReceipt(oldest).write(Receipt(ID_OLDEST, stateAttempts = 0))
        val middle = report("diagnostics", note = "middle")
        val newest = report("crash", note = "newest")
        acceptReport(ID_NEWEST)
        acceptReport(ID_MIDDLE)
        repeat(3) { answer(202) }

        val outcome = uploader(listOf(oldest, middle, newest)).upload(becauseSomeoneAsked = false)

        val posted = requests(5)
        assertEquals(listOf("/ingest/gz", "/ingest/gz"), posted.take(2).map { it.url.encodedPath })
        assertTrue(""""newest"""" in posted[0].unzipped())
        assertTrue(""""middle"""" in posted[1].unzipped())
        assertEquals(List(3) { "/ingest/state" }, posted.drop(2).map { it.url.encodedPath })
        assertEquals(
            listOf(ID_MIDDLE, ID_NEWEST, ID_OLDEST),
            posted.drop(2).map { it.headers[ReportSink.REPORT_ID_HEADER] },
        )
        assertEquals(UploadOutcome(sent = 3, kept = 0), outcome)
    }

    @Test
    fun `two reports in one run each bring a state linked to their own id, from one dump`() = runBlocking {
        acceptReport("20261114T120001-bbbbbbbb")
        acceptReport("20261114T120000-aaaaaaaa")
        answer(202)
        answer(202)
        val files = listOf(report("crash"), report("diagnostics"))

        uploader(files).upload(becauseSomeoneAsked = false)

        val posted = requests(4)
        assertEquals(
            listOf("20261114T120001-bbbbbbbb", "20261114T120000-aaaaaaaa"),
            posted.filter { it.url.encodedPath == "/ingest/state" }.map { it.headers[ReportSink.REPORT_ID_HEADER] },
        )
        assertEquals(1, dumpAsked)
        assertTrue(files.none(File::exists))
    }

    @Test
    fun `a saved state is sent on the next attempt without being built again, then the saved file goes`() =
        runBlocking {
            val saved = File(folder.root, "state-cache.gz")
            acceptReport()
            answer(503)
            val file = report("diagnostics")
            uploader(listOf(file), stateCacheFile = saved).upload(becauseSomeoneAsked = false)
            assertEquals(dumpBytes.toList(), saved.readBytes().toList())
            requests(2)
            answer(202)

            uploader(listOf(file), stateCacheFile = saved).upload(becauseSomeoneAsked = false)

            assertEquals(1, dumpAsked)
            assertEquals(dumpBytes.toList(), next().body?.toByteArray()?.toList())
            assertFalse(file.exists())
            assertFalse("the saved state is deleted once nothing is waiting for it", saved.exists())
            assertTrue(logged.any { "saved state" in it && "not built again" in it })
        }

    @Test
    fun `a saved state that is too old is built afresh`() = runBlocking {
        val saved = File(folder.root, "state-cache.gz")
        saved.writeBytes(byteArrayOf(9, 9, 9))
        saved.setLastModified(System.currentTimeMillis() - Duration.ofHours(4).toMillis())
        val file = report("diagnostics")
        ReportReceipt(file).write(Receipt(REPORT_ID, stateAttempts = 0))
        answer(202)

        uploader(listOf(file), stateCacheFile = saved).upload(becauseSomeoneAsked = false)

        assertEquals(1, dumpAsked)
        assertEquals(dumpBytes.toList(), next().body?.toByteArray()?.toList())
    }

    @Test
    fun `a state the sink refuses outright is not retried, and the log says the HTTP code`() = runBlocking {
        acceptReport()
        answer(413)
        val file = report("diagnostics")

        val outcome = uploader(listOf(file)).upload(becauseSomeoneAsked = false)

        assertFalse(file.exists())
        assertNull(receipt(file))
        assertEquals(UploadOutcome(sent = 1, kept = 0), outcome)
        assertTrue(logged.any { "HTTP 413" in it && "too large" in it && REPORT_ID in it && "not retried" in it })
        uploader(listOf(file)).upload(becauseSomeoneAsked = false)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a refusal that is not about size is logged with its code and is not retried either`() = runBlocking {
        acceptReport()
        answer(400)
        val file = report("crash")

        uploader(listOf(file)).upload(becauseSomeoneAsked = false)

        assertFalse(file.exists())
        assertTrue(logged.any { "refused" in it && "HTTP 400" in it && "not retried" in it })
    }

    @Test
    fun `a state that keeps failing to be gathered is given up on after its attempts, loudly`() = runBlocking {
        acceptReport()
        val file = report("diagnostics")
        repeat(DiagnosticsUploader.MAX_STATE_ATTEMPTS) { attempt ->
            assertTrue("still pending before attempt ${attempt + 1}", file.exists())
            uploader(listOf(file), dump = { error("the database is closed") }).upload(becauseSomeoneAsked = false)
        }

        assertFalse(file.exists())
        assertNull(receipt(file))
        assertTrue(
            logged.any {
                "giving up" in it && REPORT_ID in it && "${DiagnosticsUploader.MAX_STATE_ATTEMPTS} attempts" in it
            },
        )
        assertEquals("only the report was ever posted", 1, server.requestCount)
    }

    @Test
    fun `a state is never given up on because the Pi is busy, broken or silent`() = runBlocking {
        acceptReport()
        val file = report("diagnostics")
        val codes = listOf(503, 502, 429, 500, 504)
        codes.forEach { code ->
            answer(code)
            uploader(listOf(file)).upload(becauseSomeoneAsked = false)
        }
        server.enqueue(MockResponse.Builder().code(202).headersDelay(3, TimeUnit.SECONDS).build())
        uploader(listOf(file), sendBudget = quickTimeouts).upload(becauseSomeoneAsked = false)

        assertTrue(file.exists())
        assertEquals(Receipt(REPORT_ID, stateAttempts = 0), receipt(file))
        assertEquals(2 + codes.size, server.requestCount)

        answer(202)
        uploader(listOf(file)).upload(becauseSomeoneAsked = false)
        assertFalse(file.exists())
    }

    @Test
    fun `attempts made while the phone has no network do not use up the cap on a state`() = runBlocking {
        val file = report("diagnostics")
        ReportReceipt(file).write(Receipt(REPORT_ID, stateAttempts = 0))
        val offline = uploader(listOf(file), hasNetwork = { false })
        repeat(DiagnosticsUploader.MAX_STATE_ATTEMPTS + 2) { answer(503) }

        repeat(DiagnosticsUploader.MAX_STATE_ATTEMPTS + 2) { offline.upload(becauseSomeoneAsked = true) }

        assertTrue("an offline attempt never gives a state up", file.exists())
        assertEquals(Receipt(REPORT_ID, stateAttempts = 0), receipt(file))
        assertTrue(logged.any { "not counted" in it && "no network" in it })
    }

    @Test
    fun `a state that is too big for the phone's own limit is not posted and says so`() = runBlocking {
        acceptReport()
        val file = report("diagnostics")

        val outcome = uploader(listOf(file), stateLimitBytes = 4).upload(becauseSomeoneAsked = false)

        assertEquals(1, server.requestCount)
        assertFalse(file.exists())
        assertEquals(UploadOutcome(sent = 1, kept = 0), outcome)
        assertTrue(logged.any { "state too large" in it && "${dumpBytes.size} bytes" in it && "not sent" in it })
    }

    @Test
    fun `an older sink with no gz path gets the plain JSON, and a reply with no report id sends the state unlinked`() =
        runBlocking {
            oldSink(replyId = null)
            val file = report("diagnostics")

            uploader(listOf(file)).upload(becauseSomeoneAsked = false)

            val (gz, plain, state) = requests(3)
            assertEquals("/ingest/gz", gz.url.encodedPath)
            assertEquals("/ingest", plain.url.encodedPath)
            assertEquals("""{"kind":"diagnostics","note":"probe"}""", plain.body?.utf8())
            assertEquals("/ingest/state", state.url.encodedPath)
            assertNull(state.headers[ReportSink.REPORT_ID_HEADER])
            assertFalse(file.exists())
            assertTrue(logged.any { "no id" in it })
        }

    @Test
    fun `an older sink still gets every report, the second one without a wasted try at the gz path`() = runBlocking {
        oldSink()
        val files = listOf(report("non-fatal", note = "one"), report("non-fatal", note = "two"))

        val outcome = uploader(files).upload(becauseSomeoneAsked = false)

        assertEquals(UploadOutcome(sent = 2, kept = 0), outcome)
        assertEquals(
            listOf("/ingest/gz", "/ingest", "/ingest"),
            requests(3).map { it.url.encodedPath },
        )
        assertTrue(files.none(File::exists))
    }

    @Test
    fun `a receipt the phone cannot read still never posts the report again`() = runBlocking {
        val file = report("diagnostics")
        File(file.parentFile, file.name + ".receipt").writeText("\u0000\u0001 not a receipt")
        answer(202)

        uploader(listOf(file)).upload(becauseSomeoneAsked = false)

        assertEquals(1, server.requestCount)
        assertEquals("/ingest/state", next().url.encodedPath)
        assertFalse(file.exists())
    }

    @Test
    fun `a pending state is not posted from a phone that is signed out, and the receipt waits`() = runBlocking {
        acceptReport()
        answer(503)
        val file = report("crash")
        uploader(listOf(file)).upload(becauseSomeoneAsked = false)
        requests(2)

        uploader(listOf(file), signedIn = false).upload(becauseSomeoneAsked = true)

        assertEquals(2, server.requestCount)
        assertEquals(Receipt(REPORT_ID, stateAttempts = 0), receipt(file))
    }

    @Test
    fun `a timeout on one report does not stop the others`() = runBlocking {
        val older = report("non-fatal", note = "older")
        val newer = report("non-fatal", note = "newer")
        server.enqueue(MockResponse.Builder().code(202).headersDelay(3, TimeUnit.SECONDS).build())
        acceptReport()

        val outcome = uploader(listOf(older, newer), sendBudget = quickTimeouts).upload(becauseSomeoneAsked = false)

        assertTrue("the newest, which timed out, is kept", newer.exists())
        assertFalse("the older one still got through", older.exists())
        assertEquals(UploadOutcome(sent = 1, kept = 1, why = WaitReason.PI_NO_REPLY), outcome)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `when no report is answered at all, no state is built or sent that pass`() = runBlocking {
        val owed = report("crash", note = "owed")
        ReportReceipt(owed).write(Receipt(ID_OLDEST, stateAttempts = 0))
        val fresh = report("crash", note = "fresh")
        server.enqueue(MockResponse.Builder().code(202).headersDelay(3, TimeUnit.SECONDS).build())

        val outcome = uploader(listOf(owed, fresh), sendBudget = quickTimeouts).upload(becauseSomeoneAsked = false)

        assertEquals(1, server.requestCount)
        assertEquals(0, dumpAsked)
        assertEquals(UploadOutcome(sent = 0, kept = 2, why = WaitReason.PI_NO_REPLY), outcome)
        assertTrue(logged.any { "no report was answered" in it && "states wait" in it })
    }

    @Test
    fun `a pass that has used up its time stops and says how many it left`() = runBlocking {
        val clock = AtomicLong(1_000_000)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                clock.addAndGet(100)
                return MockResponse.Builder().code(202).body("""{"id":"$REPORT_ID"}""").build()
            }
        }
        val files = List(4) { report("non-fatal") }

        val outcome = uploader(files, passBudgetMs = 150, now = clock::get).upload(becauseSomeoneAsked = false)

        assertEquals("two were posted before the time was up", 2, outcome.sent)
        assertEquals(2, outcome.kept)
        assertTrue(logged.any { "time budget" in it && "left" in it })
    }

    @Test
    fun `a failed send asks for a retry later, with a delay and without pushing aside waiting work`() = runBlocking {
        answer(503)
        val file = report("crash")

        uploader(listOf(file)).drain(DrainTrigger.LAUNCH)

        assertEquals(1, scheduled.size)
        assertTrue(scheduled.single().delayMs > 0)
        assertFalse(scheduled.single().replaceWaiting)
        assertTrue(file.exists())
    }

    @Test
    fun `a launch with no network asks for work to run when there is signal, and posts nothing`() = runBlocking {
        val file = report("crash")

        uploader(listOf(file), hasNetwork = { false }).drain(DrainTrigger.LAUNCH)

        assertEquals(0, server.requestCount)
        assertEquals(1, scheduled.size)
        assertTrue(file.exists())
    }

    @Test
    fun `no retry is asked for when everything went, in a test run, or from the background work that retries itself`() =
        runBlocking {
            acceptReport()
            val delivered = report("non-fatal")
            uploader(listOf(delivered)).drain(DrainTrigger.LAUNCH)
            val kept = report("crash")
            uploader(listOf(kept), underInstrumentation = true).drain(DrainTrigger.LAUNCH)
            answer(503)
            uploader(listOf(kept)).drain(DrainTrigger.BACKGROUND)

            assertEquals(emptyList<Scheduled>(), scheduled)
        }

    @Test
    fun `a failed send by hand asks for no retry when sending by itself is switched off`() = runBlocking {
        answer(503)
        val file = report("crash")

        uploader(listOf(file), sendToHome = false).drain(DrainTrigger.TAP)

        assertEquals(emptyList<Scheduled>(), scheduled)
        assertTrue(file.exists())
    }

    @Test
    fun `a send that failed goes later with no launch and no tap, once the network is back`() = runBlocking {
        var online = false
        val file = report("crash")
        val phone = uploader(listOf(file), hasNetwork = { online })
        phone.drain(DrainTrigger.LAUNCH)
        assertEquals("nothing could be posted offline", 0, server.requestCount)
        assertEquals(1, scheduled.size)

        online = true
        acceptReport()
        answer(202)
        val later = phone.drain(DrainTrigger.BACKGROUND)

        assertFalse(file.exists())
        assertEquals(1, later.delivered)
        assertEquals(UploadOutcome(sent = 1, kept = 0), later.outcome)
        assertEquals(listOf(1), announced)
    }

    @Test
    fun `a send that failed on a bad link goes later from the background work with no launch and no tap`() =
        runBlocking {
            val file = report("non-fatal")
            val phone = uploader(listOf(file), sendBudget = quickTimeouts)
            server.enqueue(MockResponse.Builder().code(202).headersDelay(3, TimeUnit.SECONDS).build())
            phone.drain(DrainTrigger.LAUNCH)
            assertTrue(file.exists())
            assertEquals(1, scheduled.size)
            acceptReport()

            val later = phone.drain(DrainTrigger.BACKGROUND)

            assertFalse(file.exists())
            assertEquals(1, later.delivered)
            assertEquals(listOf(1), announced)
        }

    @Test
    fun `a delivery from a retry is announced, one made by a person's own tap is not`() = runBlocking {
        acceptReport()
        val told = CompletableDeferred<UploadOutcome>()
        uploader(listOf(report("non-fatal"))).sendDiagnosticsNow { told.complete(it) }
        assertEquals(1, withTimeout(ANSWER_WAIT_MS) { told.await() }.sent)
        assertEquals(emptyList<Int>(), announced)

        repeat(2) { acceptReport() }
        uploader(listOf(report("non-fatal"), report("non-fatal"))).drain(DrainTrigger.NETWORK_BACK)
        assertEquals(listOf(2), announced)

        repeat(3) { acceptReport() }
        uploader(List(3) { report("non-fatal") }).drain(DrainTrigger.BACKGROUND)
        assertEquals(listOf(2, 3), announced)
    }

    @Test
    fun `a report whose reply was lost goes again with the same key, so the sink can tell it is a repeat`() =
        runBlocking {
            val file = report("diagnostics")
            val phone = uploader(listOf(file), sendBudget = quickTimeouts)
            lostReply()
            phone.drain(DrainTrigger.LAUNCH)
            acceptReport()
            answer(202)

            phone.drain(DrainTrigger.BACKGROUND)

            val (first, second, state) = requests(3)
            assertEquals(file.name, first.headers[ReportSink.REPORT_KEY_HEADER])
            assertEquals(file.name, second.headers[ReportSink.REPORT_KEY_HEADER])
            assertEquals("${file.name}.state", state.headers[ReportSink.REPORT_KEY_HEADER])
        }

    @Test
    fun `waiting reports are counted for Settings, states apart from reports, and cleared when all is sent`() =
        runBlocking {
            val owed = report("crash")
            ReportReceipt(owed).write(Receipt(ID_OLDEST, stateAttempts = 1))
            val fresh = report("diagnostics")
            val phone = uploader(listOf(owed, fresh))

            phone.refreshWaiting()

            assertEquals(1, phone.waiting.value.reports)
            assertEquals(1, phone.waiting.value.statesOnly)
            assertTrue(phone.waiting.value.willSendByItself)

            acceptReport()
            repeat(2) { answer(202) }
            phone.drain(DrainTrigger.TAP)

            assertFalse(phone.waiting.value.any)
            assertEquals(ReportEnd.SENT_WITH_DETAILS, phone.waiting.value.newest)
        }

    @Test
    fun `an older report whose details are given up, or a later one that brings none, does not speak for the newest`() =
        runBlocking {
            val expired = report("crash").also { it.setLastModified(1) }
            ReportReceipt(expired).write(Receipt(ID_OLDEST, stateAttempts = 0))
            val persons = report("diagnostics")
            val files = mutableListOf(expired, persons)
            val phone = uploader(files)
            acceptReport()
            answer(202)

            phone.drain(DrainTrigger.TAP)

            assertFalse("the old one was given up", expired.exists())
            assertEquals(ReportEnd.SENT_WITH_DETAILS, phone.waiting.value.newest)
            files += report("non-fatal")
            acceptReport()
            phone.drain(DrainTrigger.TAP)
            assertFalse(phone.waiting.value.any)
            assertEquals(ReportEnd.SENT_WITH_DETAILS, phone.waiting.value.newest)
        }

    @Test
    fun `a report refused at launch is still called refused when a later tap finds nothing left to send`() =
        runBlocking {
            answer(413)
            val phone = uploader(listOf(report("crash")))

            phone.drain(DrainTrigger.LAUNCH)
            val tapped = phone.drain(DrainTrigger.TAP).outcome.fate()

            assertEquals(ReportFate.NothingLeft, tapped)
            assertEquals(
                ReportStatus.Line(R.string.report_refused),
                ReportStatus.of(tapped, phone.waiting.value),
            )
        }

    @Test
    fun `a report refused at launch is still called refused while an older one waits for its details`() = runBlocking {
        val older = report("diagnostics")
        ReportReceipt(older).write(Receipt(ID_OLDEST, stateAttempts = 0))
        answer(413)
        val phone = uploader(listOf(older, report("crash")), dump = { throw MemoryIsLow("a full phone") })
        phone.drain(DrainTrigger.LAUNCH)
        lateinit var tapped: ReportFate

        phone.drain(DrainTrigger.TAP) { tapped = it.fate() }

        assertEquals(ReportFate.Sent, tapped)
        assertEquals(1, phone.waiting.value.statesOnly)
        assertEquals(ReportStatus.Line(R.string.report_refused), ReportStatus.of(tapped, phone.waiting.value))
    }

    @Test
    fun `waiting reports say when nothing will send them by itself`() = runBlocking {
        val phone = uploader(listOf(report("crash")), sendToHome = false)

        phone.refreshWaiting()

        assertEquals(1, phone.waiting.value.reports)
        assertFalse(phone.waiting.value.willSendByItself)
        assertEquals(
            WaitingReports.NONE,
            uploader(listOf(report("crash")), signedIn = false).also {
                it.refreshWaiting()
            }.waiting.value
        )
    }

    @Test
    fun `send my state on its own posts only the dump, linked to nothing`() = runBlocking {
        answer(202)

        val result = uploader(emptyList()).sendState()

        assertEquals(StateSend.Sent(dumpBytes.size), result)
        assertEquals(1, server.requestCount)
        val posted = next()
        assertEquals("/ingest/state", posted.url.encodedPath)
        assertNull(posted.headers[ReportSink.REPORT_ID_HEADER])
    }

    @Test
    fun `send my state is refused when not signed in, in a test run, and says why`() = runBlocking {
        assertEquals(StateSend.NotSignedIn, uploader(emptyList(), signedIn = false).sendState())
        assertEquals(StateSend.TestRun, uploader(emptyList(), underInstrumentation = true).sendState())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `send my state says when low memory is why nothing was gathered`() = runBlocking {
        val lowOnMemory = uploader(emptyList(), dump = { throw MemoryIsLow("Android says so") })

        assertEquals(StateSend.LowMemory, lowOnMemory.sendState())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `send my state says when the dump could not be gathered or the sink said no`() = runBlocking {
        assertEquals(StateSend.NotGathered, uploader(emptyList(), dump = { null }).sendState())
        assertEquals(StateSend.NotGathered, uploader(emptyList(), dump = { error("boom") }).sendState())
        answer(503)
        assertEquals(StateSend.Refused, uploader(emptyList()).sendState())
    }

    @Test
    fun `a report the sink refuses as unacceptable is set aside once, never deleted and never posted again`() =
        runBlocking {
            answer(413)
            val file = report("crash")
            val name = file.name

            val outcome = uploader(listOf(file)).upload(becauseSomeoneAsked = false)

            assertFalse("the refused report left the pending folder", file.exists())
            val aside = File(file.parentFile, "refused/$name")
            assertTrue("the refused report was kept, not deleted", aside.exists())
            assertEquals(1, outcome.refused)
            assertEquals(0, outcome.kept)
            assertEquals(ReportFate.Refused(1), outcome.fate())
            assertTrue(logged.any { "set aside" in it && name in it && "413" in it })
            uploader(listOf(file)).upload(becauseSomeoneAsked = false)
            assertEquals(1, server.requestCount)
        }

    @Test
    fun `a refusal about who is asking, not about the report, keeps it to be retried`() = runBlocking {
        answer(403)
        answer(403)
        val file = report("crash")

        val outcome = uploader(listOf(file)).upload(becauseSomeoneAsked = false)

        assertTrue("a 403 is fixed by signing in again, so the report stays", file.exists())
        assertFalse(File(file.parentFile, "refused/${file.name}").exists())
        assertEquals(0, outcome.refused)
        assertEquals(1, outcome.kept)
    }

    @Test
    fun `a crash report asks for its background drain to be stored before the process can die`() {
        val uploader = uploader(emptyList())

        uploader.reportWritten("crash")
        uploader.reportWritten("non-fatal")

        assertEquals(listOf(true, false), scheduled.map { it.settle })
    }

    @Test
    fun `a report goes through the redactor on its way out and says how much changed`() = runBlocking {
        acceptReport()
        answer(202)
        val note = "made-up-home-token at https://totum.home.test/fetch from 192.0.2.9"

        uploader(listOf(report("diagnostics", note))).upload(becauseSomeoneAsked = false)

        val (sent, _) = requests(2)
        assertEquals(
            """{"kind":"diagnostics","note":"<secret> at https://totum.<home-server>/fetch from <address>"}""",
            sent.unzipped(),
        )
        assertTrue(logged.any { "1 value(s) redacted on the way out" in it })
    }

    @Test
    fun `a report the redactor fails on still arrives, with nothing unchecked in it`() = runBlocking {
        listOf("""{"kind":"handled","note":"made-up words"}""", "made-up words that are not JSON").forEach { written ->
            acceptReport()
            val file = report("handled").apply { writeText(written) }

            val outcome = uploader(listOf(file), redactor = { error("made-up words") })
                .upload(becauseSomeoneAsked = false)

            val sent = next().unzipped()
            assertTrue(sent, sent.startsWith("{") && "could not be checked" in sent)
            assertFalse(sent, "made-up words" in sent)
            assertEquals(1, outcome.sent)
        }
        assertFalse(logged.any { "made-up words" in it })
    }

    @Test
    fun `the state says how old it was, fresh or reused from the saved copy`() = runBlocking {
        val clock = 10_000_000_000L
        val saved = folder.newFile("state-cache.gz").also {
            it.writeBytes(dumpBytes)
            it.setLastModified(clock - (2 * 60 + 14) * 60_000L)
        }
        acceptReport()
        answer(202)

        uploader(listOf(report("diagnostics")), stateCacheFile = saved, now = { clock })
            .upload(becauseSomeoneAsked = false)

        val (_, state) = requests(2)
        assertEquals("state captured 2 h 14 min before it was sent", state.headers[ReportSink.STATE_AGE_HEADER])
        assertTrue(logged.any { "state captured 2 h 14 min before it was sent" in it && "reused=true" in it })
    }

    @Test
    fun `a state built just now says so`() = runBlocking {
        acceptReport()
        answer(202)

        uploader(listOf(report("diagnostics"))).upload(becauseSomeoneAsked = false)

        val (_, state) = requests(2)
        assertEquals("state captured just now", state.headers[ReportSink.STATE_AGE_HEADER])
    }

    private companion object {
        const val REPORT_ID = "20261114T120000-abcd1234"
        const val ID_OLDEST = "20261114T110000-00000001"
        const val ID_MIDDLE = "20261114T110001-00000002"
        const val ID_NEWEST = "20261114T110002-00000003"
        const val ANSWER_WAIT_MS = 10_000L
    }
}
