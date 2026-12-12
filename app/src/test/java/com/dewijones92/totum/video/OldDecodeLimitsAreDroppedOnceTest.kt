package com.dewijones92.totum.video

import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.domain.DecodeLimits
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OldDecodeLimitsAreDroppedOnceTest {

    private val saves = mutableListOf<DecodeLimits>()

    @Before
    fun noFirstUsesLeftOver() = FirstUses.resetForTest()

    @After
    fun tidyFirstUses() = FirstUses.resetForTest()

    @Test
    fun `the first time old limits are dropped on a phone it is proved in the next report`() {
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())

        restoreDecodeLimits("av01|2160|60|2|1000\navc1|1080|30|1|2000", saves::add, nowMs = 5_000)

        val proved = FirstUses.report().getValue("firstUses")
        assertTrue(proved, proved.startsWith("DECODE_LIMITS_PURGED at "))
        assertTrue(proved, "dropped=2" in proved)
        assertEquals("the emptied limits were saved with the marker", 1, saves.size)
    }

    @Test
    fun `limits that already carry the marker prove nothing and are not saved again`() {
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())
        val marked = DecodeLimits().export()

        restoreDecodeLimits(marked, saves::add, nowMs = 5_000)

        assertEquals("none yet", FirstUses.report().getValue("firstUses"))
        assertTrue(saves.isEmpty())
    }

    @Test
    fun `a phone with no saved limits proves nothing`() {
        FirstUses.configure(realPhone = true, notAPhoneBecause = "", memory = FirstUses.InMemory())

        restoreDecodeLimits("", saves::add, nowMs = 5_000)

        assertEquals("none yet", FirstUses.report().getValue("firstUses"))
    }
}
