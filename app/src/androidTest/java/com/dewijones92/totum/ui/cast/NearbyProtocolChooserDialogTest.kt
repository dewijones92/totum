package com.dewijones92.totum.ui.cast

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.cast.CastStarts
import com.dewijones92.totum.cast.DeviceSendPorts
import com.dewijones92.totum.cast.EmptyNearbyScanner
import com.dewijones92.totum.cast.InMemoryAirPlayCredentialStore
import com.dewijones92.totum.cast.NearbyDeviceController
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PairedTvsInMemory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.mainThreadScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class NearbyProtocolChooserDialogTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = mainThreadScope()

    @After
    fun tearDown() = scope.cancel()

    private fun controllerWith(
        devices: List<DiscoveredDevice>,
        playback: FakePlaybackController = FakePlaybackController(),
    ): NearbyDeviceController = NearbyDeviceController(
        scanner = EmptyNearbyScanner(devices),
        credentials = InMemoryAirPlayCredentialStore(),
        playbackController = playback,
        selectPhoneTarget = {},
        playOnPhone = {},
        ports = DeviceSendPorts(
            starts = CastStarts { 0L },
            operations = null,
            connecting = { it },
            settleHandOver = {},
            playsAskedFor = MutableStateFlow(0L),
            homeDevicePicks = MutableStateFlow(0L),
        ),
        scope = scope,
        ioDispatcher = Dispatchers.Main,
        tvs = PairedTvsInMemory("phone-test", "Test Phone"),
    )

    private fun showChooser(controller: NearbyDeviceController, device: DiscoveredDevice) {
        compose.setContent {
            TotumTheme {
                Surface(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                    NearbyProtocolChooserDialog(controller)
                }
            }
        }
        compose.runOnUiThread { controller.connect(device) }
        compose.waitForIdle()
    }

    @Test
    fun airPlayAndDlnaChooserExplainsWhyAirPlayIsRecommended() {
        val dlna = DiscoveredDevice(
            id = "dlna-lounge",
            name = "Lounge Screen",
            host = "192.168.10.30",
            port = DLNA_PORT,
            protocol = DiscoveredProtocol.DLNA,
            descriptionUrl = "http://192.168.10.30:$DLNA_PORT/desc.xml",
        )
        val multi = DiscoveredDevice(
            id = "airplay-lounge",
            name = "Lounge Screen",
            host = "192.168.10.30",
            port = AIRPLAY_PORT,
            protocol = DiscoveredProtocol.AIRPLAY,
            requiresPairing = false,
            alternatives = listOf(dlna),
        )
        val playback = FakePlaybackController()
        val controller = controllerWith(listOf(multi), playback)
        showChooser(controller, multi)

        compose.onNodeWithTag(NEARBY_CHOOSER_DIALOG_TAG).assertIsDisplayed()
        compose.onNodeWithTag(NEARBY_CHOOSER_OPTION_PREFIX + "airplay").assertIsDisplayed()
        compose.onNodeWithTag(NEARBY_CHOOSER_OPTION_PREFIX + "dlna").assertIsDisplayed()
        val airplayReason = context.getString(R.string.nearby_protocol_reason_airplay)
        val expectedTop = context.getString(R.string.nearby_chooser_recommended, airplayReason)
        val dlnaReason = context.getString(R.string.nearby_protocol_reason_dlna)
        compose.onNodeWithTag(NEARBY_CHOOSER_REASON_PREFIX + "airplay", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals(expectedTop)
        compose.onNodeWithTag(NEARBY_CHOOSER_REASON_PREFIX + "dlna", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals(dlnaReason)

        TestShots.take("nearby-protocol-chooser", withoutToasts = true)

        compose.onNodeWithTag(NEARBY_CHOOSER_OPTION_PREFIX + "dlna").performScrollTo().performClick()
        compose.waitForIdle()

        assertNull(controller.protocolChoiceState.value)
        assertEquals(DiscoveredProtocol.DLNA, playback.nearbyConnects.single().first.protocol)
    }

    @Test
    fun allFourProtocolsShowDistinctPlainEnglishReasons() {
        val chromecast = DiscoveredDevice(
            id = "cc-study",
            name = "Study Screen",
            host = "192.168.10.40",
            port = CHROMECAST_PORT,
            protocol = DiscoveredProtocol.CHROMECAST,
            routeId = "route-study",
        )
        val airplay = DiscoveredDevice(
            id = "ap-study",
            name = "Study Screen",
            host = "192.168.10.40",
            port = AIRPLAY_PORT,
            protocol = DiscoveredProtocol.AIRPLAY,
            requiresPairing = false,
        )
        val dlna = DiscoveredDevice(
            id = "dlna-study",
            name = "Study Screen",
            host = "192.168.10.40",
            port = DLNA_PORT,
            protocol = DiscoveredProtocol.DLNA,
            descriptionUrl = "http://192.168.10.40:$DLNA_PORT/desc.xml",
        )
        val multi = DiscoveredDevice(
            id = "totum-tv-study",
            name = "Study Screen",
            host = "192.168.10.40",
            port = TOTUM_TV_PORT,
            protocol = DiscoveredProtocol.TOTUM_TV,
            deviceId = "tv-study",
            requiresPairing = true,
            alternatives = listOf(chromecast, airplay, dlna),
        )
        val controller = controllerWith(listOf(multi))
        showChooser(controller, multi)

        val topReason = context.getString(
            R.string.nearby_chooser_recommended,
            context.getString(R.string.nearby_protocol_reason_totum_tv),
        )
        compose.onNodeWithTag(NEARBY_CHOOSER_OPTION_PREFIX + "totum_tv").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(NEARBY_CHOOSER_REASON_PREFIX + "totum_tv", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals(topReason)
        compose.onNodeWithTag(NEARBY_CHOOSER_OPTION_PREFIX + "chromecast").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(NEARBY_CHOOSER_REASON_PREFIX + "chromecast", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals(context.getString(R.string.nearby_protocol_reason_chromecast))
        compose.onNodeWithTag(NEARBY_CHOOSER_OPTION_PREFIX + "airplay").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(NEARBY_CHOOSER_REASON_PREFIX + "airplay", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals(context.getString(R.string.nearby_protocol_reason_airplay))
        compose.onNodeWithTag(NEARBY_CHOOSER_OPTION_PREFIX + "dlna").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag(NEARBY_CHOOSER_REASON_PREFIX + "dlna", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextEquals(context.getString(R.string.nearby_protocol_reason_dlna))
    }

    private companion object {
        const val TOTUM_TV_PORT = 8766
        const val CHROMECAST_PORT = 8009
        const val AIRPLAY_PORT = 7000
        const val DLNA_PORT = 1600
    }
}
