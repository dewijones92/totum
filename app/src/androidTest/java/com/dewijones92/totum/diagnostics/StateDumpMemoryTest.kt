package com.dewijones92.totum.diagnostics

import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.diagnostics.StateDump
import com.dewijones92.totum.data.testing.LargeLibrary
import com.dewijones92.totum.data.testing.WholeTreeDump
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class StateDumpMemoryTest {

    private class Peak {
        @Volatile var running = true
        var heap = heapNow()
        var native = Debug.getNativeHeapAllocatedSize()

        fun sample() {
            heap = maxOf(heap, heapNow())
            native = maxOf(native, Debug.getNativeHeapAllocatedSize())
        }
    }

    @Test
    fun aLargeLibrarysStateIsBuiltInLittleMemory() {
        val library = LargeLibrary()
        val inputs = library.inputs()
        val preferences = library.preferences()
        StateDump.build(LargeLibrary(scale = SMALL).inputs(), preferences)
        repeat(2) {
            Runtime.getRuntime().gc()
            Runtime.getRuntime().runFinalization()
            Thread.sleep(SETTLE_MS)
        }

        val heapBefore = heapNow()
        val nativeBefore = Debug.getNativeHeapAllocatedSize()
        val peak = Peak()
        val sampler = thread(name = "memory-sampler") {
            while (peak.running) {
                peak.sample()
                Thread.sleep(SAMPLE_MS)
            }
        }
        val began = System.nanoTime()
        val dump = StateDump.build(inputs, preferences, LargeLibrary.INSTALL_ID)
        val tookMs = (System.nanoTime() - began) / NANOS_PER_MS
        peak.sample()
        peak.running = false
        sampler.join()

        val sha256 = LargeLibrary.sha256(LargeLibrary.textOf(dump.gzipped).replace(ADDED_SINCE, ""))
        val line = "state dump of a made-up library ${dump.counts}: ${dump.gzipped.size} bytes gzipped, " +
            "built in ${tookMs}ms, sha256 of the text as ADR 266 found it $sha256, " +
            "java heap ${heapBefore / MB} MB before and ${peak.heap / MB} MB at most, " +
            "native heap ${nativeBefore / MB} MB before and ${peak.native / MB} MB at most"
        Log.i(Diag.LOGCAT_TAG, "dewidebug $line")
        keep("state-dump-memory", line)
        assertTrue(line, peak.native - nativeBefore < MOST_MORE_NATIVE_MB * MB)
        assertTrue(line, peak.heap - heapBefore < MOST_MORE_HEAP_MB * MB)
        assertTrue(line, tookMs < MOST_MS)
    }

    @Test
    fun onAndroidADumpIsWhatTheWholeTreeAndEveryRuleGave() {
        (1..OTHER_LIBRARIES).forEach { seed ->
            val library = LargeLibrary(seed, scale = SMALL)
            val inputs = library.inputs()
            val preferences = library.preferences()

            val dump = StateDump.build(inputs, preferences, LargeLibrary.INSTALL_ID)

            val whole = WholeTreeDump(inputs, preferences, LargeLibrary.INSTALL_ID)
            assertEquals("library $seed", whole.text, LargeLibrary.textOf(dump.gzipped))
        }
    }

    @Test
    fun onAndroidNoPlantedSecretIsInADumpInWhateverLettersItsNameIsWritten() {
        val library = LargeLibrary(scale = SMALL)
        val inputs = library.inputs()

        val dump = StateDump.build(inputs, library.preferences(), LargeLibrary.INSTALL_ID)

        val text = LargeLibrary.textOf(dump.gzipped)
        val secrets = library.planted + library.plantedInOtherLetters + library.hosts + library.keysInAddresses(inputs)
        secrets.forEach { assertFalse("\"$it\" is in the dump", text.contains(it, ignoreCase = true)) }
    }

    private fun keep(name: String, text: String) {
        val dir = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        File(dir).apply { mkdirs() }.resolve("$name.txt").writeText(text + "\n")
    }

    private companion object {
        const val MB = 1024L * 1024L
        const val NANOS_PER_MS = 1_000_000L
        const val SAMPLE_MS = 20L
        const val SETTLE_MS = 500L
        const val SMALL = 0.02
        const val ADDED_SINCE = ",\"updatedAtEpochMs\":null"
        const val OTHER_LIBRARIES = 3
        const val MOST_MORE_NATIVE_MB = 50L
        const val MOST_MORE_HEAP_MB = 75L
        const val MOST_MS = 60_000L

        fun heapNow(): Long = Runtime.getRuntime().run { totalMemory() - freeMemory() }
    }
}
