package com.dewijones92.totum.cast

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PairedTvsInMemory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.targets.InMemoryPlayOn
import com.dewijones92.totum.targets.InMemoryTargetColours
import com.dewijones92.totum.targets.TargetsRepository
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.cast.LocalNearbyDevices
import com.dewijones92.totum.ui.cast.NEARBY_OPTION_PREFIX
import com.dewijones92.totum.ui.cast.VPN_SEARCH_WARNING_BODY_TAG
import com.dewijones92.totum.ui.cast.VPN_SEARCH_WARNING_CONTINUE_TAG
import com.dewijones92.totum.ui.cast.VPN_SEARCH_WARNING_DIALOG_TAG
import com.dewijones92.totum.ui.cast.VPN_SEARCH_WARNING_SETTINGS_TAG
import com.dewijones92.totum.ui.mainThreadScope
import com.dewijones92.totum.ui.queue.PLAY_ON_ROW_TAG
import com.dewijones92.totum.ui.queue.PlayOnRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class VpnDeviceSearchWarningTest {

    @get:Rule
    val compose = createComposeRule()

    private val scope = mainThreadScope()

    @After
    fun tearDown() = scope.cancel()

    private val deskScreen = DiscoveredDevice(
        id = "dlna-desk-screen",
        name = "Desk Screen",
        host = "192.168.10.21",
        port = 1600,
        protocol = DiscoveredProtocol.DLNA,
        descriptionUrl = "http://192.168.10.21:1600/desc.xml",
    )

    private val hallSpeaker = DiscoveredDevice(
        id = "dlna-hall-speaker",
        name = "Hall Speaker",
        host = "192.168.10.22",
        port = 1600,
        protocol = DiscoveredProtocol.DLNA,
        descriptionUrl = "http://192.168.10.22:1600/desc.xml",
    )

    private val emptyApi = object : TargetsApi {
        override suspend fun targets(): HomeAnswer<TargetsAnswer> = HomeAnswer.Ok(TargetsAnswer(emptyList()))
        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
            HomeAnswer.No("unused")
    }

    private fun buildController(scanner: EmptyNearbyScanner): NearbyDeviceController = NearbyDeviceController(
        scanner = scanner,
        credentials = InMemoryAirPlayCredentialStore(),
        playbackController = FakePlaybackController(),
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

    private fun showPicker(scanner: EmptyNearbyScanner) {
        val repo = TargetsRepository(
            emptyApi,
            { Requester("test", "Test Phone") },
            InMemoryTargetColours(),
            scope,
            playOn = InMemoryPlayOn(),
            unmetered = { false },
        )
        val controller = buildController(scanner)
        compose.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalNearbyDevices provides controller) {
                    PlayOnRow(repo, padStatusBar = false)
                }
            }
        }
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithTag(PLAY_ON_ROW_TAG).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun vpnWarningDialogAppearsWhenSearchingWithVpnActiveAndDoesNotLoopOnScanTicks() {
        val scanner = EmptyNearbyScanner(
            initial = listOf(deskScreen),
            initialVpnBlocking = false,
            initialVpnActive = true,
        )
        showPicker(scanner)

        compose.onNodeWithText("📱 This phone ▾").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(VPN_SEARCH_WARNING_DIALOG_TAG).assertIsDisplayed()
        compose.onNodeWithText("⚠️ VPN is on").assertIsDisplayed()
        compose.onNodeWithTag(VPN_SEARCH_WARNING_BODY_TAG).assertIsDisplayed()
        compose.onNodeWithTag(VPN_SEARCH_WARNING_CONTINUE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(VPN_SEARCH_WARNING_SETTINGS_TAG).assertIsDisplayed()
        TestShots.take("vpn-device-search-warning", withoutToasts = true)

        compose.onNodeWithTag(VPN_SEARCH_WARNING_CONTINUE_TAG).performClick()
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithTag(VPN_SEARCH_WARNING_DIALOG_TAG).fetchSemanticsNodes().size)
        compose.onNodeWithTag(NEARBY_OPTION_PREFIX + deskScreen.id).assertIsDisplayed()

        scanner.mutableDevices.value = listOf(deskScreen, hallSpeaker)
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithTag(VPN_SEARCH_WARNING_DIALOG_TAG).fetchSemanticsNodes().size)
        compose.onNodeWithTag(NEARBY_OPTION_PREFIX + hallSpeaker.id).assertIsDisplayed()
    }

    @Test
    fun vpnWarningDialogDoesNotAppearWhenSearchingWithVpnOff() {
        val scanner = EmptyNearbyScanner(
            initial = listOf(deskScreen),
            initialVpnBlocking = false,
            initialVpnActive = false,
        )
        showPicker(scanner)

        compose.onNodeWithText("📱 This phone ▾").performClick()
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithTag(VPN_SEARCH_WARNING_DIALOG_TAG).fetchSemanticsNodes().size)
        compose.onNodeWithTag(NEARBY_OPTION_PREFIX + deskScreen.id).assertIsDisplayed()
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
