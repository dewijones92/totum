package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class StorageUsageTest {

    @Test
    fun `bytes read as a person would say them`() {
        assertEquals("512\u00A0B", formatBytes(512))
        assertEquals("1\u00A0KB", formatBytes(1_000))
        assertEquals("412\u00A0KB", formatBytes(412_900))
        assertEquals("1.5\u00A0MB", formatBytes(1_540_000))
        assertEquals("1.29\u00A0GB", formatBytes(1_288_490_189))
    }

    /** "5 MB" rather than "5.0 MB" — the decimal is only there when it says something. */
    @Test
    fun `a whole number keeps no decimal point`() {
        assertEquals("5\u00A0MB", formatBytes(5 * BYTES_PER_MB))
        assertEquals("2\u00A0GB", formatBytes(2 * BYTES_PER_GB))
    }

    /** One 1,957,617,746-byte film read 1.8 GB on its card and 1.96 GB in a report (#355). */
    @Test
    fun `a size is counted in thousands, as Android's own settings count it`() {
        assertEquals("1.96\u00A0GB", formatBytes(1_957_617_746))
        assertEquals("999\u00A0KB", formatBytes(999_999))
        assertEquals("1\u00A0MB", formatBytes(BYTES_PER_MB))
        assertEquals("1\u00A0GB", formatBytes(BYTES_PER_GB))
    }

    @Test
    fun `an empty library costs nothing`() {
        assertEquals(0, StorageUsage.Empty.usedBytes)
        assertEquals(0, StorageUsage.Empty.itemCount)
        assertEquals("0\u00A0B", formatBytes(StorageUsage.Empty.usedBytes))
    }
}
