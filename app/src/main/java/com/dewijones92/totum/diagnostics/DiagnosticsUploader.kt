package com.dewijones92.totum.diagnostics

import android.os.Build
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.ReportRedactor
import com.dewijones92.totum.data.ask.state.StateScrub
import com.dewijones92.totum.data.diagnostics.ReportCleaner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Sends pending reports to the sink and deletes them once accepted.
 *
 * Runs at launch rather than at crash time: at crash time the process is dying and a
 * network call would likely be killed mid-flight, so the crash handler only writes to
 * disk and a later drain does the sending. A drain that cannot finish asks [scheduler] for
 * background work that runs once there is signal (ADR 0206), so a report no longer waits for
 * the next launch or a tap.
 *
 * Reports and states have a lock each (ADR 0263): a new report never waits behind a state, and a state
 * being sent in parts lets it go first between two of them.
 *
 * **Nothing is uploaded from a test run.** Of 106 reports on the sink in September, **100 came
 * from an emulator and six from Dewi's phone** — the "26 unread reports" failure the triage
 * feature was built to prevent, recreated at a much higher rate, burying the reports that are
 * someone actually telling us something.
 *
 * The discriminator is **instrumentation, not the device**, and getting that wrong cost a whole
 * round: guarding only the automatic launch-time upload achieved close to nothing, because the
 * tests generating the noise are HAND-SENDS by construction — `DiagnosticsContentTest` and
 * `DiagnosticsNoteBoxTest` drive `sendDiagnostics()`, the same seam the Settings button drives,
 * and neither is excluded from the ordinary CI job. No `Build` heuristic can separate those from
 * a person, because on the device they are identical. Whether a test runner is in the process
 * separates them exactly.
 *
 * A person tapping "Send diagnostics" on an emulator still sends — that is where this app gets
 * debugged, and a button that silently did nothing while the UI said "Sent" would be worse than
 * the noise it avoided.
 *
 * [onAnEmulator] remains as a secondary guard on the AUTOMATIC path only, for an emulator someone
 * is driving by hand. Its false-positive cost is bounded by the same rule: a misdetected phone
 * still gets its report out the moment the button is tapped.
 */
@Suppress("TooManyFunctions")
public class DiagnosticsUploader(
    private val pending: () -> List<File>,
    client: OkHttpClient,
    private val scope: CoroutineScope,
    endpoint: () -> String? = HomeServerAuth::reportEndpoint,
    private val onAnEmulator: () -> Boolean = ::runningOnAnEmulator,
    private val underInstrumentation: () -> Boolean = ::runningUnderInstrumentation,
    private val signedIn: () -> Boolean = HomeServerAuth::signedIn,
    private val sendToHome: () -> Boolean = { true },
    dump: suspend (BuildFor) -> ByteArray? = { null },
    unfinishedBuildFor: () -> List<String> = { emptyList() },
    wentWithoutState: (String) -> Unit = {},
    stateLimitBytes: Long = DEFAULT_STATE_LIMIT_BYTES,
    private val hasNetwork: () -> Boolean = { true },
    stateCacheFile: File? = null,
    private val scheduler: ReportRetryScheduler = NoReportRetry,
    private val now: () -> Long = System::currentTimeMillis,
    passBudgetMs: Long = DEFAULT_PASS_BUDGET_MS,
    sendBudget: SendBudget = SendBudget.DEFAULT,
    private val announceDelivery: (Int) -> Unit = {},
    private val tidy: () -> Unit = {},
    partSentFile: File? = null,
    weakLink: () -> Boolean = { false },
    pause: suspend (Long) -> Unit = { delay(it) },
    private val redactor: () -> ReportRedactor = { StateScrub.IDENTIFIERS },
) {
    private val partSent = PartSentLog(partSentFile, now)
    private val sink = ReportSink(client, endpoint, sendBudget, now, partSent, weakLink = weakLink, pause = pause)
    private val stateCache = StateCache(stateCacheFile, now) { bytes ->
        partSent.of(PartSentLog.STATE)?.let { it.unfinished && it.total == bytes } == true
    }
    private val reportLock = Mutex()
    private val stateLock = Mutex()

    /** Who is waiting to hear about a report by name; each answers whether it was still waiting. */
    private val tellWhenSettled = ConcurrentHashMap<String, (UploadOutcome) -> Boolean>()
    private val standing = ReportStanding(pending, signedIn, ::canSendByItself, partSent, now)
    private val limits = DrainLimits(pending, passBudgetMs, now, hasNetwork, ::refreshWaiting)
    private val states = OwedStates(
        pending,
        sink,
        StateSource(
            dump,
            stateCache,
            SharedBuild(scope, BUILD_GRACE_MS),
            stateLimitBytes,
            unfinishedBuildFor,
            wentWithoutState,
        ),
        standing,
        limits,
        ::letReportsGoFirst,
    )
    public val waiting: StateFlow<WaitingReports> = standing.waiting

    /** Whether a report that cannot go now will be tried again without anyone asking. */
    public fun retriesByItself(): Boolean = canSendByItself()

    public fun refreshWaiting(): Unit = standing.refresh()

    /** A new report is on disk: shows it in Settings and asks for background work to send it. */
    public fun reportWritten(kind: String) {
        runCatching {
            refreshWaiting()
            if (kind == HAND_SENT_KIND) return
            if (!canSendByItself()) {
                Diag.log("diagnostics", "a $kind report was written; sending by itself is off, so nothing is queued")
                return
            }
            scheduler.schedule(
                "a $kind report was written",
                delayMs = 0,
                replaceWaiting = true,
                settleBeforeReturning = kind == CRASH_KIND,
            )
        }.warnOnFailure("a $kind report was written but could not be queued to send")
    }

    /** The automatic upload at launch — suppressed on an emulator. See the class note. */
    public fun uploadPending(): Unit = drainNow(DrainTrigger.LAUNCH)

    /**
     * A person tapped "Send diagnostics". Goes from an emulator as well as a phone — but still not
     * from a test run, because the tests that flooded the sink drove this very method.
     *
     * [onDone] is called once, as soon as the reports have been tried: with what became of [report] when one is
     * named, whichever pass carried it, and otherwise of every waiting report. The state follows on its own.
     */
    public fun sendDiagnosticsNow(report: File? = null, onDone: (UploadOutcome) -> Unit = {}) {
        val told = AtomicBoolean()
        val tell: (UploadOutcome) -> Boolean = { outcome ->
            told.compareAndSet(false, true).also { first -> if (first) onDone(outcome) }
        }
        report?.let { tellWhenSettled[it.name] = tell }
        scope.launch(Dispatchers.IO) {
            try {
                drain(DrainTrigger.TAP, answersForAll = report == null) { all ->
                    tell(if (report == null) all else outcomeOf(report, all.why))
                }
            } finally {
                report?.let { tellWhenSettled.remove(it.name) }
            }
        }
    }

    public fun sendStateNow(onDone: (StateSend) -> Unit = {}) {
        scope.launch(Dispatchers.IO) { onDone(sendState()) }
    }

    public fun drainNow(trigger: DrainTrigger) {
        scope.launch(Dispatchers.IO) { drain(trigger) }
    }

    internal suspend fun upload(
        becauseSomeoneAsked: Boolean,
        trigger: DrainTrigger = if (becauseSomeoneAsked) DrainTrigger.TAP else DrainTrigger.LAUNCH,
    ): UploadOutcome = drain(trigger).outcome

    /** [answersForAll]: whoever started this hears about every report on their screen, so no notice is needed. */
    internal suspend fun drain(
        trigger: DrainTrigger,
        answersForAll: Boolean = trigger == DrainTrigger.TAP,
        afterReports: (UploadOutcome) -> Unit = {},
    ): DrainReport = try {
        standing.passBegins()
        drainOnce(trigger, answersForAll, afterReports)
    } finally {
        standing.passEnds()
    }

    private fun canSendByItself(): Boolean =
        signedIn() && sendToHome() && !underInstrumentation() && !onAnEmulator()

    /** For the state block of a report: what waits, and how far a part-sent one has got. */
    public fun diagnostics(): Map<String, String> = standing.diagnostics()

    private suspend fun drainOnce(
        trigger: DrainTrigger,
        answersForAll: Boolean,
        afterReports: (UploadOutcome) -> Unit,
    ): DrainReport {
        val becauseSomeoneAsked = trigger == DrainTrigger.TAP
        reportLock.withLock { runCatching { tidy() }.warnOnFailure("waiting reports could not be tidied") }
        val waiting = pending()
        fun over(outcome: UploadOutcome, suppressed: Boolean): DrainReport {
            afterReports(outcome)
            return DrainReport(outcome, delivered = 0, suppressed = suppressed)
        }
        if (waiting.isEmpty()) {
            Diag.log("diagnostics", "nothing pending to upload (${trigger.label})")
            stateLock.withLock { forgetSettled(emptyList()) }
            return over(UploadOutcome(sent = 0, kept = 0), suppressed = false)
        }
        val kept = UploadOutcome(sent = 0, kept = waiting.size)
        if (whyHeldBack(waiting.size, becauseSomeoneAsked)) return over(kept, suppressed = true)
        val waitingKb = waiting.sumOf { it.length() } / BYTES_PER_KB
        val owed = waiting.count { ReportReceipt(it).read() != null }
        if (!becauseSomeoneAsked && !hasNetwork()) {
            Diag.log(
                "diagnostics",
                "${trigger.label}: ${waiting.size} item(s), $waitingKb KB waiting ($owed owed a state); " +
                    "the phone has no network, so nothing is posted now",
            )
            standing.why = WaitReason.NO_NETWORK
            standing.detailsWhy = WaitReason.NO_NETWORK
            Diag.log("diagnostics", "dewidebug ${trigger.label}: waiting because ${WaitReason.NO_NETWORK.logWords}")
            if (trigger != DrainTrigger.BACKGROUND) {
                askForRetry(trigger, "no network", delayMs = 0, WaitReason.NO_NETWORK)
            }
            return over(kept.copy(why = WaitReason.NO_NETWORK), suppressed = false)
        }
        Diag.log(
            "diagnostics",
            "${trigger.label}: uploading ${waiting.size} item(s), $waitingKb KB on the phone " +
                "(${waiting.size - owed} report(s) to send, $owed owed a state)",
        )
        val pass = DrainPass(trigger, now(), answersForAll)
        reportLock.withLock { sendFreshReports(pass) }
        standing.why = pass.why
        standing.detailsWhy = null
        refreshWaiting()
        announceNew(pass)
        afterReports(
            UploadOutcome(sent = owed + pass.delivered, kept = fresh().size, refused = pass.refused, why = pass.why),
        )
        stateLock.withLock {
            states.sendOwed(pass)
            forgetSettled(pending())
        }
        return passOver(pass)
    }

    private fun passOver(pass: DrainPass): DrainReport {
        val trigger = pass.trigger
        val left = pending()
        val why = (pass.detailsWhy ?: pass.why).takeIf { left.isNotEmpty() }
        standing.why = pass.why.takeIf { left.isNotEmpty() }
        standing.detailsWhy = pass.detailsWhy.takeIf { left.isNotEmpty() }
        val outcome = UploadOutcome(sent = pass.settled, kept = left.size, refused = pass.refused, why = why)
        if (why != null) {
            Diag.log(
                "diagnostics",
                "dewidebug ${trigger.label}: ${left.size} report(s) still waiting because ${why.logWords}",
            )
        }
        Diag.log(
            "diagnostics",
            "${trigger.label}: pass over, ${pass.delivered} report(s) newly accepted, ${pass.settled} settled, " +
                "${pass.refused} refused and set aside, ${left.size} still waiting, " +
                "bytes moved forward=${pass.moved}, ${now() - pass.startedMs} ms",
        )
        announceNew(pass)
        if (left.isNotEmpty() && trigger != DrainTrigger.BACKGROUND) {
            askForRetry(trigger, "${left.size} left", RETRY_DELAY_MS, why, startAfresh = pass.progressed)
        }
        return DrainReport(outcome, pass.delivered, suppressed = false, progressed = pass.progressed)
    }

    /**
     * A person who is told by their own screen is not told by a notification as well. A tap that sends one report
     * tells them about that one only, so older reports that go out with it still get the notice.
     */
    private fun announceNew(pass: DrainPass) {
        val news = pass.delivered - pass.announced
        pass.announced = pass.delivered
        if (news <= 0 || pass.answersForAll) return
        Diag.log("diagnostics", "dewidebug ${pass.trigger.label}: showing a notice for $news delivered report(s)")
        runCatching { announceDelivery(news) }
            .warnOnFailure("the delivery notice for $news report(s) could not be shown")
    }

    private fun forgetSettled(left: List<File>) {
        val stateOwed = left.any { ReportReceipt(it).read() != null }
        if (!stateOwed) stateCache.clear()
        partSent.keepOnly(left.map { it.name }.toSet() + if (stateOwed) setOf(PartSentLog.STATE) else emptySet())
    }

    private fun fresh(): List<File> = pending().filter { ReportReceipt(it).read() == null }

    private fun outcomeOf(report: File, why: WaitReason?): UploadOutcome = when {
        File(File(report.parentFile, DiagnosticsStore.REFUSED_DIR), report.name).exists() ->
            UploadOutcome(sent = 0, kept = 0, refused = 1)
        !report.exists() || ReportReceipt(report).read() != null -> UploadOutcome(sent = 1, kept = 0)
        else -> UploadOutcome(sent = 0, kept = 1, why = why)
    }

    private fun whyHeldBack(count: Int, becauseSomeoneAsked: Boolean): Boolean {
        // Said rather than silent in every case: "my report never arrived" has to be
        // answerable, and the answer here is a deliberate one.
        if (underInstrumentation()) {
            Diag.log("diagnostics", "suppressed $count report(s) — this is a test run")
            return true
        }
        if (!becauseSomeoneAsked && onAnEmulator()) {
            Diag.log("diagnostics", "suppressed $count report(s) — this is an emulator")
            return true
        }
        if (!signedIn()) {
            Diag.log(
                "diagnostics",
                "kept $count report(s) on the phone: not signed in to a home server, so nothing " +
                    "is sent to one (asked by a person=$becauseSomeoneAsked); a signed-out phone reports " +
                    "through GitHub from Settings",
            )
            return true
        }
        if (!becauseSomeoneAsked && !sendToHome()) {
            Diag.log(
                "diagnostics",
                "kept $count report(s) on the phone: sending reports to the home server is switched " +
                    "off, so nothing is posted automatically; Settings offers GitHub and the crash screen " +
                    "can still send by hand",
            )
            return true
        }
        return false
    }

    private fun askForRetry(
        trigger: DrainTrigger,
        why: String,
        delayMs: Long,
        reason: WaitReason?,
        startAfresh: Boolean = false,
    ) {
        if (!canSendByItself()) {
            Diag.log("diagnostics", "no retry queued after ${trigger.label} ($why): sending by itself is off here")
            return
        }
        runCatching { scheduler.schedule("${trigger.label}: $why", delayMs, replaceWaiting = startAfresh) }
            .onSuccess {
                Diag.log(
                    "diagnostics",
                    "retry queued after ${trigger.label} ($why), in at least ${delayMs / MS_PER_SECOND} s " +
                        "(waiting because ${reason?.logWords ?: "no reason was recorded"})",
                )
            }
            .warnOnFailure("a retry could not be queued after ${trigger.label} ($why)")
    }

    internal suspend fun sendState(): StateSend = when {
        underInstrumentation() -> states.refused(StateSend.TestRun, "this is a test run")
        !signedIn() -> states.refused(StateSend.NotSignedIn, "not signed in to a home server")
        else -> states.sendNow()
    }

    private suspend fun sendFreshReports(pass: DrainPass) {
        while (true) {
            if (limits.outOfTime(pass, pass.handled)) return
            val file = fresh().filter { it.name !in pass.handled }.maxByOrNull { it.name } ?: return
            pass.handled += file.name
            if (uploadFresh(file, pass)) pass.settled++
        }
    }

    private suspend fun letReportsGoFirst(pass: DrainPass) {
        val new = fresh().count { it.name !in pass.handled }
        if (new == 0) return
        Diag.log("diagnostics", "${pass.trigger.label}: $new new report(s) go ahead of the state being sent")
        reportLock.withLock { sendFreshReports(pass) }
        announceNew(pass)
    }

    private fun cleaned(file: File): String {
        val rules = runCatching { redactor() }
        val report = ReportCleaner { text -> rules.getOrThrow().redact(text) }.clean(file.readText())
        Diag.log(
            "diagnostics",
            "report ${file.name}: ${report.changedValues} value(s) redacted on the way out, " +
                "${report.uncheckedValues} left out because they could not be checked",
        )
        return report.text
    }

    private suspend fun uploadFresh(file: File, pass: DrainPass): Boolean {
        val kind = reportKind(file)
        val bytes = file.length()
        pass.attempted++
        val reply = replyOr("upload failed, keeping ${file.name}") {
            sink.postReport(cleaned(file), "report", key = file.name, trip = limits.trip(pass))
        }
        if (reply.code != null) pass.answered++
        Diag.log(
            "diagnostics",
            "report ${file.name} kind=$kind $bytes bytes sent=${reply.accepted} http=${reply.code}" +
                if (reply.accepted) "" else "; kept on the phone, goes again with the same key",
        )
        if (!reply.accepted) {
            if (!reply.refusesThisReport) pass.why = limits.waitReasonFor(reply)
            if (reply.refusesThisReport) {
                val why = "the sink refused it with HTTP ${reply.code}, which it would refuse again"
                val aside = DiagnosticsStore.setAside(file, why) != null
                if (aside && kind in STATE_KINDS) standing.ended(file.name, ReportEnd.REFUSED)
                if (aside) {
                    pass.refused++
                    tellWhenSettled.remove(file.name)?.invoke(UploadOutcome(sent = 0, kept = 0, refused = 1))
                }
            }
            return false
        }
        pass.delivered++
        partSent.forget(file.name)
        // Somebody told "will retry" already gets the ordinary notice now that it has gone.
        val toldNow = tellWhenSettled.remove(file.name)?.invoke(UploadOutcome(sent = 1, kept = 0)) == true
        if (toldNow) pass.announced++
        if (kind !in STATE_KINDS) {
            file.delete()
            Diag.log("diagnostics", "no state sent for ${file.name}: a $kind report brings none")
            return true
        }
        standing.ended(file.name, ReportEnd.SENT)
        val accepted = Receipt(reply.reportId(), stateAttempts = 0)
        Diag.log(
            "diagnostics",
            if (accepted.reportId == null) {
                "report ${file.name} accepted with no id in the reply, so its state will go unlinked"
            } else {
                "report ${file.name} accepted as ${accepted.reportId}; its state follows"
            },
        )
        val written = runCatching { ReportReceipt(file).write(accepted) }
        if (written.isFailure) {
            file.delete()
            Diag.warn(
                "diagnostics",
                "no receipt could be kept for ${file.name}; dropping it rather than send it twice",
                written.exceptionOrNull(),
            )
            return true
        }
        return false
    }

    internal companion object {
        const val MAX_STATE_ATTEMPTS = 5
        const val BUILD_GRACE_MS = 10_000L
        const val DEFAULT_PASS_BUDGET_MS = 8L * 60 * 1000
        const val RETRY_DELAY_MS = 30_000L
        const val MS_PER_SECOND = 1000L
        const val DEFAULT_STATE_LIMIT_BYTES = 31L * 1024 * 1024
        const val BYTES_PER_KB = 1024L
        const val HAND_SENT_KIND = "diagnostics"
        const val CRASH_KIND = "crash"
        val STATE_KINDS = setOf(CRASH_KIND, "diagnostics")
    }
}

internal fun Result<*>.warnOnFailure(message: String) {
    onFailure { error -> Diag.warn("diagnostics", message, error) }
}

public enum class DrainTrigger(val label: String) {
    LAUNCH("app launch"),
    TAP("a person asked"),
    BACKGROUND("background work"),
    NETWORK_BACK("the network came back or got better"),
}

internal data class DrainReport(
    val outcome: UploadOutcome,
    val delivered: Int,
    val suppressed: Boolean,
    val progressed: Boolean = false,
)

public data class UploadOutcome(
    val sent: Int,
    val kept: Int,
    val refused: Int = 0,
    val why: WaitReason? = null,
)

public sealed interface StateSend {
    public data class Sent(val bytes: Int) : StateSend
    public data object NotSignedIn : StateSend
    public data object TestRun : StateSend
    public data object NotGathered : StateSend
    public data object LowMemory : StateSend
    public data object Refused : StateSend
}

/**
 * Whether this is an emulator rather than somebody's phone.
 *
 * **`HARDWARE` first, because it is the only stable one.** The running AVD reports
 * `FINGERPRINT=google/sdk_gphone64_x86_64/emu64xa:15/…`, `PRODUCT=sdk_gphone64_x86_64`,
 * `MODEL=sdk_gphone64_x86_64`, `HARDWARE=ranchu`, `DEVICE=emu64xa` — measured with `adb getprop`,
 * not assumed. So a `FINGERPRINT.contains("emulator")` check does NOT fire (it says `emu64xa`),
 * and the naming Google has already changed twice (`sdk_phone_armv7` → `sdk_google_phone_x86` →
 * `sdk_gphone64_x86_64`) is the only thing the obvious clauses match on.
 *
 * `ranchu` (and the older `goldfish`) is the QEMU machine type every AOSP, Google-APIs, ATD and
 * Play-Store image reports, across API levels, and it is what CI's image reports too. `vbox`
 * covers Genymotion. The product/model clauses stay as a belt-and-braces for an image that
 * overrides the hardware string.
 */
public fun runningOnAnEmulator(): Boolean =
    Build.HARDWARE in EMULATOR_HARDWARE ||
        Build.DEVICE.startsWith("emu") ||
        Build.FINGERPRINT.startsWith("generic") ||
        Build.FINGERPRINT.contains("vbox") ||
        Build.FINGERPRINT.contains("emulator", ignoreCase = true) ||
        Build.FINGERPRINT.contains("sdk_gphone") ||
        Build.PRODUCT.startsWith("sdk") ||
        Build.PRODUCT.contains("emulator") ||
        Build.MODEL.contains("Emulator") ||
        Build.MODEL.contains("Android SDK built for")

/** QEMU machine types: `goldfish` is the classic emulator, `ranchu` everything since API 25-ish. */
private val EMULATOR_HARDWARE: Set<String> = setOf("ranchu", "goldfish", "vbox86", "android_x86")

/**
 * Whether a test runner is in this process.
 *
 * Instrumentation loads the test APK's classes into the app's own process, so a class that only
 * the test configurations depend on is present exactly when a test is driving. `androidx.test` is
 * an `androidTestImplementation` dependency and never ships in the app, so this is false in every
 * build Dewi installs.
 *
 * The device cannot answer this question. `DiagnosticsContentTest` calls the same
 * `sendDiagnostics()` the Settings button calls, on the same emulator Dewi debugs on — identical
 * in every `Build` property. What differs is that one of them has a test runner in the process.
 */
public fun runningUnderInstrumentation(): Boolean =
    runCatching { Class.forName("androidx.test.platform.app.InstrumentationRegistry") }.isSuccess
