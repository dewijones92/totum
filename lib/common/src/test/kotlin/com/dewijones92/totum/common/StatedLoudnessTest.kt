package com.dewijones92.totum.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatedLoudnessTest {

    @Test
    fun `the relative number is measured from -14, as YouTube's own absolute number shows`() {
        assertEquals(-18.55, StatedLoudness(absoluteLkfs = null, relativeDb = -4.55).lufs!!, 0.001)
        assertEquals(-18.55, StatedLoudness(absoluteLkfs = -18.55, relativeDb = -4.55).lufs!!, 0.001)
    }

    @Test
    fun `nothing, a zero and a number no recording has are all unknown`() {
        assertNull(StatedLoudness(null, null).lufs)
        assertNull(StatedLoudness(absoluteLkfs = null, relativeDb = 0.0).lufs)
        assertNull(StatedLoudness(absoluteLkfs = 0.0, relativeDb = 0.0).lufs)
        assertNull(StatedLoudness(absoluteLkfs = -90.0, relativeDb = null).lufs)
        assertNull(StatedLoudness(absoluteLkfs = null, relativeDb = 20.0).lufs)
    }

    @Test
    fun `tracks that differ give no answer, and tracks that agree give the loudest`() {
        val original = StatedLoudness(-18.55, null)
        assertEquals(-18.4, listOf(original, StatedLoudness(-18.4, null)).agreedLufs()!!, 0.001)
        assertNull(listOf(original, StatedLoudness(-23.0, null)).agreedLufs())
        assertEquals(-18.55, listOf(original, StatedLoudness(null, null)).agreedLufs()!!, 0.001)
        assertNull(emptyList<StatedLoudness>().agreedLufs())
    }
}
