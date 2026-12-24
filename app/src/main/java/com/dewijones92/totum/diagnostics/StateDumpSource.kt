package com.dewijones92.totum.diagnostics

import android.content.Context
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.state.AppStateInputs
import com.dewijones92.totum.data.diagnostics.StateDump
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.CoroutineContext

/**
 * Builds one state dump at a time, behind everything the person is doing (ADR 266): on a quiet thread, begun only when
 * the phone has room for a whole one, held at a row while the phone runs low, and stopped when that lasts or when
 * nobody wants it (ADR 269). A build that got to its end is always returned.
 */
internal class StateDumpSource(
    private val inputs: suspend (reading: (String) -> Unit) -> AppStateInputs,
    private val preferences: () -> Map<String, Map<String, Any?>>,
    private val installId: () -> String,
    private val memory: BuildMemory,
    private val journal: StateBuildJournal = StateBuildJournal(null),
    private val owed: () -> List<String> = { emptyList() },
    private val work: CoroutineDispatcher = quietWork,
    private val sampling: CoroutineDispatcher = Dispatchers.Default,
    private val pause: suspend (Long) -> Unit = { delay(it) },
    private val hold: (Long) -> Unit = Thread::sleep,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val oneAtATime = Mutex()
    private var stoppedAtMs: Long? = null

    suspend fun gzipped(who: BuildFor = BuildFor.A_TAP): ByteArray = oneAtATime.withLock {
        waitForMemory(who)
        val asker = currentCoroutineContext()
        withContext(NonCancellable) { measured { meter -> build(who, asker, meter) } }
    }

    private fun oneStoppedLately(): Boolean = stoppedAtMs?.let { now() - it in 0L until AFTER_A_STOP_MS } == true

    private suspend fun waitForMemory(who: BuildFor) {
        var waitedMs = 0L
        while (true) {
            val phone = memory.phone()
            val needed = MemoryRule.toBegin(who, phone, oneStoppedLately())
            if (phone.availableBytes >= needed) return
            val numbers = "for $who with ${mb(phone.availableBytes)} MB available of the ${mb(needed)} MB it takes " +
                "to begin (Android's line is ${mb(phone.lineBytes)} MB, one stopped lately=${oneStoppedLately()})"
            if (waitedMs == 0L) Diag.log("diagnostics", "dewidebug the state build waits: $numbers")
            if (waitedMs >= MOST_WAIT_MS) {
                journal.notBegun(numbers)
                throw MemoryIsLow("no state build was begun after $waitedMs ms, $numbers")
            }
            pause(LOOK_AGAIN_MS)
            waitedMs += LOOK_AGAIN_MS
        }
    }

    private suspend fun measured(build: suspend (BuildMeter) -> StateDump.Built): ByteArray = coroutineScope {
        val meter = BuildMeter(memory)
        val sampler = launch(sampling) {
            while (true) {
                delay(SAMPLE_MS)
                meter.sample()
            }
        }
        journal.begin(owed(), meter.memoryNow())
        var built: StateDump.Built? = null
        try {
            val finished = withContext(work) {
                try {
                    build(meter)
                } finally {
                    meter.end()
                }
            }
            built = finished
            finished.gzipped
        } finally {
            sampler.cancel()
            told(built, meter)
        }
    }

    private suspend fun build(who: BuildFor, asker: CoroutineContext, meter: BuildMeter): StateDump.Built {
        val watch = object : StateDump.Watch {
            override fun stage(name: String) {
                meter.stage(name)
                journal.reached(name, meter.memoryNow())
                everyRow()
            }

            override fun everyRow() {
                asker.ensureActive()
                if (hasGrownTooBig(meter) || isTooLow(who, meter)) clearRubbish(meter)
                if (hasGrownTooBig(meter)) {
                    throw BuildGrewTooBig("the state build had taken ${mb(meter.grownBytes)} MB of its own")
                }
                if (isTooLow(who, meter)) holdStill(who, asker, meter)
            }
        }
        val given = inputs { part -> watch.stage("reading $part") }
        watch.stage("reading preferences")
        val files = preferences()
        return StateDump.build(given, files, installId(), watch) {
            journal.earlier() + "🔨 this one, while its last lines are written: ${meter.words()}"
        }
    }

    private fun clearRubbish(meter: BuildMeter) {
        val words = meter.clearRubbish()
        Diag.log("diagnostics", "dewidebug the state build cleared its rubbish at \"${meter.reached()}\": $words")
    }

    private fun hasGrownTooBig(meter: BuildMeter): Boolean = meter.grownBytes > MemoryRule.MOST_OF_OUR_OWN

    private fun isTooLow(who: BuildFor, meter: BuildMeter): Boolean =
        meter.phone.availableBytes < MemoryRule.floor(who, meter.phone)

    /** Keeps what has been read, because reading it all again would cost the phone more than waiting does. */
    private fun holdStill(who: BuildFor, asker: CoroutineContext, meter: BuildMeter) {
        var heldMs = 0L
        while (isTooLow(who, meter)) {
            asker.ensureActive()
            if (heldMs >= MOST_HOLD_MS) {
                stoppedAtMs = now()
                throw MemoryIsLow(
                    "the phone had ${mb(meter.phone.availableBytes)} MB available, still under the " +
                        "${mb(MemoryRule.floor(who, meter.phone))} MB a build for $who gives way at, after $heldMs ms",
                )
            }
            hold(SAMPLE_MS)
            heldMs += SAMPLE_MS
            meter.sample()
        }
        Diag.log(
            "diagnostics",
            "dewidebug the state build stood still for $heldMs ms at \"${meter.reached()}\" and goes on",
        )
    }

    private fun told(built: StateDump.Built?, meter: BuildMeter) {
        if (built == null) {
            val words = "stopped at the stage \"${meter.reached()}\" after ${meter.tookMs()}ms; ${meter.words()}"
            journal.stopped(words)
            Diag.log("diagnostics", "dewidebug state dump not built: $words")
            return
        }
        stoppedAtMs = null
        val words = "built in ${meter.tookMs()}ms: ${built.gzipped.size} bytes gzipped; ${meter.words()}"
        journal.finished(words)
        Diag.log(
            "diagnostics",
            "dewidebug state dump $words; counts ${built.counts}, ${built.keptFiles} preference file(s) kept, " +
                "${built.skippedFiles.size} credential file(s) left out ${built.skippedFiles}, " +
                "${built.droppedKeys} secret key(s) dropped, ${built.redactedValues} value(s) redacted",
        )
    }

    private fun mb(bytes: Long): Long = bytes / MemoryRule.BYTES_PER_MB

    private companion object {
        const val LOOK_AGAIN_MS = 5_000L
        const val MOST_WAIT_MS = 30_000L
        const val MOST_HOLD_MS = 20_000L
        const val AFTER_A_STOP_MS = 10L * 60 * 1000
        const val SAMPLE_MS = 100L
    }
}

internal fun reportsOwedAState(context: Context): List<String> =
    DiagnosticsStore.pending(context).filter { ReportReceipt(it).read() != null }.map { it.name }

internal fun preferencesOf(context: Context): Map<String, Map<String, Any?>> =
    File(context.dataDir, "shared_prefs").listFiles { file -> file.extension == "xml" }
        .orEmpty()
        .map { it.nameWithoutExtension }
        .sorted()
        .associateWith { name -> context.getSharedPreferences(name, Context.MODE_PRIVATE).all }
