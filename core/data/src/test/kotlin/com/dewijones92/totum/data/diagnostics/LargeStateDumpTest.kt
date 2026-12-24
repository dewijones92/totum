package com.dewijones92.totum.data.diagnostics

import com.dewijones92.totum.data.testing.LargeLibrary
import org.junit.Assert.assertEquals
import org.junit.Test
import java.lang.management.ManagementFactory

class LargeStateDumpTest {

    @Test
    fun `a large library's dump is byte for byte what it was before the build was made small`() {
        val library = LargeLibrary()
        val inputs = library.inputs()
        val preferences = library.preferences()
        val allocatedBefore = allocated()
        val began = System.nanoTime()
        val dump = StateDump.build(inputs, preferences, LargeLibrary.INSTALL_ID)
        val tookMs = (System.nanoTime() - began) / NANOS_PER_MS
        val allocatedMb = (allocated() - allocatedBefore) / MB

        val measured = "${LargeLibrary.sha256(dump.gzipped)} dropped=${dump.droppedKeys} " +
            "redacted=${dump.redactedValues} gzipped=${dump.gzipped.size} took=${tookMs}ms allocated=${allocatedMb}MB"
        assertEquals("not recorded yet", measured)
    }

    private fun allocated(): Long =
        (ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean).currentThreadAllocatedBytes

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
        const val MB = 1024L * 1024L
    }
}
