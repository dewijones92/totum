package com.dewijones92.totum.support

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lines are an API 35 emulator's own, shortened. */
class MobileDataReachesTheInternetTest {

    @Test
    fun mobileDataWaitingBehindWifiIsSeen() {
        assertTrue(mobileDataReachesTheInternet(network("MOBILE[HSPA]", "CELLULAR", "NOT_VPN&VALIDATED&NOT_ROAMING")))
    }

    @Test
    fun mobileDataThatNeverReachedTheInternetIsNotTakenForItsScore() {
        assertFalse(mobileDataReachesTheInternet(network("MOBILE[HSPA]", "CELLULAR", "NOT_VPN&NOT_ROAMING")))
    }

    @Test
    fun wifiDoesNotStandInForMobileData() {
        val both = network("WIFI", "WIFI", "NOT_VPN&VALIDATED") + "\n" + network("MOBILE[HSPA]", "CELLULAR", "NOT_VPN")

        assertFalse(mobileDataReachesTheInternet(both))
    }

    private fun network(info: String, transport: String, more: String) =
        "NetworkAgentInfo{network{101}  ni{$info CONNECTED} Score(Policies : EVER_EVALUATED&IS_VALIDATED ; " +
            "KeepConnected : 0)  nc{[ Transports: $transport Capabilities: INTERNET&NOT_RESTRICTED&TRUSTED&$more " +
            "LinkUpBandwidth>=1800Kbps]}  factorySerialNumber=4}"
}
