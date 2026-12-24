package com.dewijones92.totum.diagnostics

import android.os.Debug
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.state.AppStateInputs
import com.dewijones92.totum.data.diagnostics.StateDump
import com.dewijones92.totum.data.testing.LargeLibrary
import com.dewijones92.totum.data.testing.WholeTreeDump
import kotlinx.coroutines.runBlocking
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
        private val heapBefore = heapNow()
        private val nativeBefore = Debug.getNativeHeapAllocatedSize()
        private var heap = heapBefore
        private var native = nativeBefore

        @Volatile private var running = true
        private val sampler = thread(name = "memory-sampler") {
            while (running) {
                sample()
                Thread.sleep(SAMPLE_MS)
            }
        }

        val moreHeap: Long get() = heap - heapBefore
        val moreNative: Long get() = native - nativeBefore

        fun stop() {
            running = false
            sampler.join()
            sample()
        }

        override fun toString(): String =
            "java heap ${heapBefore / MB} MB before and ${heap / MB} MB at most, " +
                "native heap ${nativeBefore / MB} MB before and ${native / MB} MB at most"

        private fun sample() {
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
        settle()

        val peak = Peak()
        val began = System.nanoTime()
        val dump = StateDump.build(inputs, preferences, LargeLibrary.INSTALL_ID)
        val tookMs = (System.nanoTime() - began) / NANOS_PER_MS
        peak.stop()

        val sha256 = LargeLibrary.sha256(LargeLibrary.textOf(dump.gzipped).replace(ADDED_SINCE, ""))
        val line = "state dump of a made-up library ${dump.counts}: ${dump.gzipped.size} bytes gzipped, " +
            "built in ${tookMs}ms, sha256 of the text as ADR 266 found it $sha256, $peak"
        Log.i(Diag.LOGCAT_TAG, "dewidebug $line")
        keep("state-dump-memory", line)
        assertTrue(line, peak.moreNative < MOST_MORE_NATIVE_MB * MB)
        assertTrue(line, peak.moreHeap < MOST_MORE_HEAP_MB * MB)
        assertTrue(line, tookMs < MOST_MS)
    }

    @Test
    fun aLargeLibraryIsReadFromTheDatabaseAndBuiltInLittleMemory() = runBlocking {
        val library = LargeLibrary()
        var made: AppStateInputs? = library.inputs()
        val disk = LibraryOnDisk(
            InstrumentationRegistry.getInstrumentation().targetContext,
            library,
            checkNotNull(made),
        )
        try {
            disk.fill(checkNotNull(made))
            made = null
            val journal = StateBuildJournal(null)
            val preferences = library.preferences()
            val source = StateDumpSource(
                inputs = { reading -> disk.source.inputs(reading) },
                preferences = { preferences },
                installId = { LargeLibrary.INSTALL_ID },
                memory = RoomyMemory(AndroidBuildMemory(InstrumentationRegistry.getInstrumentation().targetContext)),
                journal = journal,
            )
            settle()

            val peak = Peak()
            val dump = source.gzipped()
            peak.stop()

            val line = "read from a database: ${dump.size} bytes gzipped, $peak; " +
                journal.diagnostics().getValue("stateDump.last")
            Log.i(Diag.LOGCAT_TAG, "dewidebug $line")
            keep("state-reading-memory", line)
            assertTrue(line, peak.moreNative < MOST_MORE_NATIVE_READING_MB * MB)
            assertTrue(line, peak.moreHeap < MOST_MORE_HEAP_READING_MB * MB)
        } finally {
            disk.close()
        }
    }

    private class RoomyMemory(android: BuildMemory) : BuildMemory by android {
        override fun phone(): PhoneMemory = PhoneMemory(ROOMY_MB * MB, lineBytes = 0)
    }

    private fun settle() = repeat(2) {
        Runtime.getRuntime().gc()
        Runtime.getRuntime().runFinalization()
        Thread.sleep(SETTLE_MS)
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
        const val ROOMY_MB = 4_096L
        const val ADDED_SINCE = ",\"updatedAtEpochMs\":null"
        const val OTHER_LIBRARIES = 3
        const val MOST_MORE_NATIVE_MB = 50L
        const val MOST_MORE_HEAP_MB = 75L
        const val MOST_MORE_NATIVE_READING_MB = 40L
        const val MOST_MORE_HEAP_READING_MB = 60L
        const val MOST_MS = 60_000L

        fun heapNow(): Long = Runtime.getRuntime().run { totalMemory() - freeMemory() }
    }
}
