package com.dewijones92.totum.cast

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VpnSearchWarningGateTest {

    @Test
    fun `when VPN is off opening search proceeds immediately with no dialog`() {
        val gate = VpnSearchWarningGate("play-on-row")

        assertTrue(gate.requestOpen(vpnActive = false))
        assertFalse(gate.dialogVisible)
    }

    @Test
    fun `when VPN is on opening search shows the warning dialog instead of opening directly`() {
        val gate = VpnSearchWarningGate("play-on-row")

        assertFalse(gate.requestOpen(vpnActive = true))
        assertTrue(gate.dialogVisible)
    }

    @Test
    fun `continuing dismisses the warning and does not re-open during the same search`() {
        val gate = VpnSearchWarningGate("play-on-row")

        assertFalse(gate.requestOpen(vpnActive = true))
        assertTrue(gate.dialogVisible)

        assertTrue(gate.continueSearch())
        assertFalse(gate.dialogVisible)

        assertTrue(gate.requestOpen(vpnActive = true))
        assertFalse(gate.dialogVisible)
    }

    @Test
    fun `closing search resets the gate so a later search while VPN is still on warns again`() {
        val gate = VpnSearchWarningGate("target-chips-more")

        assertFalse(gate.requestOpen(vpnActive = true))
        gate.continueSearch()
        assertTrue(gate.requestOpen(vpnActive = true))

        gate.searchClosed()

        assertFalse(gate.requestOpen(vpnActive = true))
        assertTrue(gate.dialogVisible)
    }

    @Test
    fun `dismissing without continuing keeps warning active for the next open attempt`() {
        val gate = VpnSearchWarningGate("play-on-sheet")

        assertFalse(gate.requestOpen(vpnActive = true))
        assertTrue(gate.dialogVisible)

        gate.dismiss()
        assertFalse(gate.dialogVisible)

        assertFalse(gate.requestOpen(vpnActive = true))
        assertTrue(gate.dialogVisible)
    }
}
