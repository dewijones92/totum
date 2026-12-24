package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.data.testing.LargeLibrary
import com.dewijones92.totum.data.testing.WholeTreeDump
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.management.ManagementFactory

class LargeStateDumpTest {

    private class Stopped : RuntimeException()

    private class Counting(private val stopAtRow: Int = Int.MAX_VALUE) : StateDump.Watch {
        val stages = mutableListOf<String>()
        var rows = 0

        override fun stage(name: String) {
            stages += name
        }

        override fun everyRow() {
            rows++
            if (rows == stopAtRow) throw Stopped()
        }
    }

    private fun textOf(dump: StateDump.Built): String = LargeLibrary.textOf(dump.gzipped)

    @Test
    fun `a large library's dump is what the whole tree gave, for less than half the memory`() {
        val library = LargeLibrary()
        val inputs = library.inputs()
        val preferences = library.preferences()
        val atStart = allocated()
        val began = System.nanoTime()
        val dump = StateDump.build(inputs, preferences, LargeLibrary.INSTALL_ID)
        val tookMs = (System.nanoTime() - began) / NANOS_PER_MS
        val allocatedNow = allocated() - atStart
        val whole = WholeTreeDump(inputs, preferences, LargeLibrary.INSTALL_ID)
        val allocatedByTheTree = allocated() - atStart - allocatedNow

        val text = textOf(dump)
        assertTrue("differs at character ${text.commonPrefixWith(whole.text).length}", whole.text == text)
        assertEquals(whole.droppedKeys, dump.droppedKeys)
        assertEquals(whole.redactedValues, dump.redactedValues)
        assertTrue("took $tookMs ms", tookMs < MOST_MS)
        assertTrue(
            "allocated ${allocatedNow / MB} MB, the whole tree ${allocatedByTheTree / MB} MB",
            allocatedNow < allocatedByTheTree / 2,
        )
    }

    @Test
    fun `other made-up libraries give the same dump as the whole tree too`() {
        (1..OTHER_LIBRARIES).forEach { seed ->
            val library = LargeLibrary(seed, scale = SMALL)
            val inputs = library.inputs()
            val preferences = library.preferences()

            val text = textOf(StateDump.build(inputs, preferences, LargeLibrary.INSTALL_ID))

            assertEquals("library $seed", WholeTreeDump(inputs, preferences, LargeLibrary.INSTALL_ID).text, text)
        }
    }

    @Test
    fun `no secret planted in the library is in the dump`() {
        val library = LargeLibrary(scale = SMALL)
        val inputs = library.inputs()
        val preferences = library.preferences()
        val given = "${inputs.backup.settings.values} $preferences"
        val keys = library.keysInAddresses(inputs)
        library.planted.forEach { assertTrue("\"$it\" was never planted", it in given) }
        assertTrue("only ${keys.size} keys in addresses", keys.size > inputs.backup.subscriptions.size)

        val text = textOf(StateDump.build(inputs, preferences, LargeLibrary.INSTALL_ID))

        (library.planted + library.hosts + keys).forEach {
            assertFalse("\"$it\" is in the dump", text.contains(it, ignoreCase = true))
        }
    }

    @Test
    fun `a build stops at the very row where it is told to, in every stage`() {
        val library = LargeLibrary(scale = SMALL)
        val inputs = library.inputs()
        val all = Counting()
        StateDump.build(inputs, library.preferences(), watch = all)

        assertEquals(listOf("rows", "backup", "state", "preferences"), all.stages)
        val stagesReached = (1..all.rows step (all.rows / STOPS)).map { row ->
            val watch = Counting(stopAtRow = row)
            assertThrows(Stopped::class.java) { StateDump.build(inputs, library.preferences(), watch = watch) }
            assertEquals(row, watch.rows)
            watch.stages.last()
        }
        assertTrue(stagesReached.toString(), stagesReached.toSet().containsAll(listOf("rows", "backup", "state")))
    }

    private fun allocated(): Long =
        (ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean).currentThreadAllocatedBytes

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
        const val MB = 1024L * 1024L
        const val MOST_MS = 60_000L
        const val SMALL = 0.02
        const val OTHER_LIBRARIES = 12
        const val STOPS = 40
    }
}
