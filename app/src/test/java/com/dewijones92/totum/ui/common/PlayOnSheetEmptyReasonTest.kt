package com.dewijones92.totum.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayOnSheetEmptyReasonTest {

    @Test
    fun `home unreachable wins when the item can play on a home device`() {
        assertEquals(
            PlayOnSheetEmptyReason.HOME_UNREACHABLE,
            playOnSheetEmptyReason(canUseHome = true, homeUnreachable = true, vpnBlockingLan = false),
        )
        assertEquals(
            PlayOnSheetEmptyReason.HOME_UNREACHABLE,
            playOnSheetEmptyReason(canUseHome = true, homeUnreachable = true, vpnBlockingLan = true),
        )
    }

    @Test
    fun `vpn blocking explains missing nearby devices when home is not unreachable`() {
        assertEquals(
            PlayOnSheetEmptyReason.VPN_BLOCKING,
            playOnSheetEmptyReason(canUseHome = true, homeUnreachable = false, vpnBlockingLan = true),
        )
        assertEquals(
            PlayOnSheetEmptyReason.VPN_BLOCKING,
            playOnSheetEmptyReason(canUseHome = false, homeUnreachable = true, vpnBlockingLan = true),
        )
    }

    @Test
    fun `away from home with no nearby devices and no vpn blocking says no TVs were found`() {
        assertEquals(
            PlayOnSheetEmptyReason.NO_TVS_FOUND,
            playOnSheetEmptyReason(canUseHome = true, homeUnreachable = false, vpnBlockingLan = false),
        )
        assertEquals(
            PlayOnSheetEmptyReason.NO_TVS_FOUND,
            playOnSheetEmptyReason(canUseHome = false, homeUnreachable = false, vpnBlockingLan = false),
        )
    }
}
