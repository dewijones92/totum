package com.dewijones92.totum.ui.settings

import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.mobiledata.MobileDataState
import com.dewijones92.totum.mobiledata.reachedLimit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DataLimitTextTest {

    private val limits = DATA_LIMITS_MB.filter { it > 0 }

    @Test
    fun `each limit is offered as a round size`() {
        assertEquals(listOf("500\u00A0MB", "1\u00A0GB", "2\u00A0GB", "5\u00A0GB"), limits.map(::limitText))
    }

    @Test
    fun `use stops at the very size its limit shows, and a tenth of a megabyte before it is still under`() {
        limits.forEach { limit ->
            val reached = firstByteOver(limit)

            assertEquals(limitText(limit), formatBytes(reached))
            assertFalse(used(reached - TENTH_OF_A_MEGABYTE).reachedLimit(limit))
        }
    }

    private fun firstByteOver(limit: Int): Long {
        var under = 0L
        var over = Long.MAX_VALUE / 2
        while (over - under > 1) {
            val middle = (under + over) / 2
            if (used(middle).reachedLimit(limit)) over = middle else under = middle
        }
        assertTrue(used(over).reachedLimit(limit))
        return over
    }

    private fun used(bytes: Long) = MobileDataState(LocalDate.of(2026, 12, 26), bytes, metered = true)

    private companion object {
        const val TENTH_OF_A_MEGABYTE = 100_000L
    }
}
