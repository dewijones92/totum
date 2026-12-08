package com.dewijones92.totum.exsurge

import com.dewijones92.totum.R
import com.dewijones92.totum.ui.settings.timingSteppers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExsurgeTimingSettingsTest {

    private val stepAwareOnly = listOf(
        R.string.exsurge_settings_walk,
        R.string.exsurge_settings_steady_minutes,
        R.string.exsurge_settings_steady_steps,
        R.string.exsurge_settings_walk_window,
    )

    private fun labels(stepAware: Boolean) = timingSteppers(stepAware).map { it.label }

    @Test
    fun `a plain timer shows none of the sliders only the step-aware clock reads`() {
        val shown = labels(stepAware = false)
        stepAwareOnly.forEach { assertFalse("slider $it on a plain timer", it in shown) }
    }

    @Test
    fun `a plain timer still shows every slider it does read`() {
        val shown = labels(stepAware = false)
        listOf(
            R.string.exsurge_settings_sitting,
            R.string.exsurge_settings_break,
            R.string.exsurge_settings_steps,
            R.string.exsurge_settings_snooze,
            R.string.exsurge_settings_call_interval,
            R.string.exsurge_settings_rise_timeout,
            R.string.exsurge_settings_mid_cue_minutes,
            R.string.exsurge_settings_pause_minutes,
            R.string.exsurge_settings_flat_nudge_minutes,
        ).forEach { assertTrue("slider $it missing on a plain timer", it in shown) }
    }

    @Test
    fun `the step-aware clock shows every slider`() {
        val shown = labels(stepAware = true)
        stepAwareOnly.forEach { assertTrue("slider $it missing on the step-aware clock", it in shown) }
        assertEquals(timingSteppers(stepAwareClock = true).size, shown.size)
        assertEquals(stepAwareOnly.size, shown.size - labels(stepAware = false).size)
    }
}
