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
 * Builds one state dump at a time, behind everything the person is doing (ADR 266): on a quiet thread, only while
 * Android has memory to spare, and stopped at the next row when nobody wants it or memory runs low. A build that
 * got to its end is always returned.
 */
internal class StateDumpSource(
    private val inputs: suspend () -> AppStateInputs,
    private val preferences: () -> Map<String, Map<String, Any?>>,
    private val installId: () -> String,
    private val memory: BuildMemory,
    private val journal: StateBuildJournal = StateBuildJournal(null),
    private val owed: () -> List<String> = { emptyList() },
    private val work: CoroutineDispatcher = quietWork,
    private val sampling: CoroutineDispatcher = Dispatchers.Default,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    private val oneAtATime = Mutex()

    suspend fun gzipped(): ByteArray = oneAtATime.withLock {
        waitForMemory()
        val asker = currentCoroutineContext()
        withContext(NonCancellable) { measured { meter -> build(asker, meter) } }
    }

    private suspend fun waitForMemory() {
        var waitedMs = 0L
        while (memory.isLow()) {
            if (waitedMs == 0L) {
                Diag.log("diagnostics", "dewidebug Android says memory is low; the state build waits for it to pass")
            }
            if (waitedMs >= MOST_WAIT_MS) {
                throw MemoryIsLow("Android still said memory is low after $waitedMs ms, so no state build was begun")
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

    private suspend fun build(asker: CoroutineContext, meter: BuildMeter): StateDump.Built {
        val watch = object : StateDump.Watch {
            override fun stage(name: String) {
                meter.stage(name)
                journal.reached(name, meter.memoryNow())
                everyRow()
            }

            override fun everyRow() {
                asker.ensureActive()
                if (meter.memoryLow) throw MemoryIsLow("Android said memory is low during the state build")
            }
        }
        watch.stage("reading")
        return StateDump.build(inputs(), preferences(), installId(), watch)
    }

    private fun told(built: StateDump.Built?, meter: BuildMeter) {
        if (built == null) {
            val words = "stopped at the stage \"${meter.reached()}\" after ${meter.tookMs()}ms; ${meter.words()}"
            journal.stopped(words)
            Diag.log("diagnostics", "dewidebug state dump not built: $words")
            return
        }
        val words = "built in ${meter.tookMs()}ms: ${built.gzipped.size} bytes gzipped; ${meter.words()}"
        journal.finished(words)
        val leftOut = built.leftOut
        Diag.log(
            "diagnostics",
            "dewidebug state dump $words; counts ${built.counts}, ${built.keptFiles} preference file(s) kept, " +
                "${leftOut.credentialFiles.size} credential file(s) left out ${leftOut.credentialFiles}, " +
                "${leftOut.unclassifiedFiles.size} file(s) nobody has classified left out " +
                "${leftOut.unclassifiedFiles}, " +
                "${built.droppedKeys} secret key(s) dropped, ${built.redactedValues} value(s) redacted",
        )
    }

    private companion object {
        const val LOOK_AGAIN_MS = 5_000L
        const val MOST_WAIT_MS = 30_000L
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
