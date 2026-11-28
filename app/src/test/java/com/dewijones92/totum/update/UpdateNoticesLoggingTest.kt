package com.dewijones92.totum.update

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateNoticesLoggingTest {

    @Test
    fun `a download that reports every percent is logged every ten, so it cannot fill the event tail`() {
        val logged = (0..100).filter { logsProgressAt(it) }

        assertEquals(listOf(0, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100), logged)
    }

    @Test
    fun `a notice with no percentage is always logged`() {
        assertEquals(true, logsProgressAt(null))
    }
}
