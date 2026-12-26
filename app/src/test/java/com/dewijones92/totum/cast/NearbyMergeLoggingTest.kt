package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.LogOnChange
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NearbyMergeLoggingTest {

    private var changes = LogOnChange("cast-discovery")

    @Before
    fun setUp() {
        Breadcrumbs.clear()
        changes = LogOnChange("cast-discovery")
    }

    @After
    fun tearDown() {
        Breadcrumbs.clear()
    }

    private fun said() = Breadcrumbs.snapshot().filter { it.tag == "cast-discovery" }.map { it.message }

    private val counts = NearbyMergeCounts(
        chromecasts = 2,
        airplays = 1,
        dlnas = 3,
        atHome = true,
        homeHosts = 1,
        homeLabels = 1,
        shown = 4,
    )

    @Test
    fun `a rescan that finds the same devices says nothing more`() {
        repeat(25) { AndroidNearbyScanner.logNearbyMerge(counts, changes) }

        assertEquals(said().toString(), 1, said().size)
        assertTrue(
            said().single(),
            "raw=6 (tv=0, cc=2, ap=1, dlna=3)" in said().single() && "shown=4" in said().single()
        )
    }

    @Test
    fun `a device appearing or leaving is said`() {
        AndroidNearbyScanner.logNearbyMerge(counts, changes)
        AndroidNearbyScanner.logNearbyMerge(counts.copy(dlnas = 4, shown = 5), changes)
        AndroidNearbyScanner.logNearbyMerge(counts.copy(dlnas = 4, shown = 5), changes)
        AndroidNearbyScanner.logNearbyMerge(counts, changes)

        assertEquals(said().toString(), 3, said().size)
    }

    @Test
    fun `arriving home changes the line even when the counts of devices do not`() {
        AndroidNearbyScanner.logNearbyMerge(counts.copy(atHome = false, homeHosts = 0, homeLabels = 0), changes)
        AndroidNearbyScanner.logNearbyMerge(counts, changes)

        assertEquals(said().toString(), 2, said().size)
    }
}
