package com.dewijones92.totum.homeserver

import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.WifiLanNetwork
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test

class ThisDevicesAddressTest {

    @Test
    fun theAddressOnMyDevicesIsOneOfTheWifiThatCastingUses() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val wifi = WifiLanNetwork.activeWifiInterface(context)
        assumeNotNull(wifi)

        val told = factsOfThisDevice(context).homeAddress

        val onTheWifi = wifi!!.interfaceAddresses.mapNotNull { it.address.hostAddress }
        assertTrue("\"$told\" is none of $onTheWifi", told in onTheWifi)
    }
}
