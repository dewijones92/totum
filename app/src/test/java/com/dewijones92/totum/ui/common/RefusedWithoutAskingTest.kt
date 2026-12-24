package com.dewijones92.totum.ui.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RefusedWithoutAskingTest {
    @Test
    fun `Android saying no by itself leads to the settings page`() {
        assertTrue(refusedWithoutAsking(granted = false, explainBefore = false, explainAfter = false))
    }

    @Test
    fun `a person who just said no, once or for good, is left alone`() {
        assertFalse(refusedWithoutAsking(granted = false, explainBefore = false, explainAfter = true))
        assertFalse(refusedWithoutAsking(granted = false, explainBefore = true, explainAfter = false))
    }

    @Test
    fun `a yes needs nothing more`() {
        assertFalse(refusedWithoutAsking(granted = true, explainBefore = false, explainAfter = false))
    }
}
