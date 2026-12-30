package com.dewijones92.totum.cast

import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PairedTvsInMemory
import com.dewijones92.totum.playback.cast.tv.StayChoice
import com.dewijones92.totum.playback.fake.FakePlaybackController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WhoseTvIsAskedTest {
    private val tvs = PairedTvsInMemory("phone-1", "A phone")
    private val totumTv = DiscoveredDevice(
        id = "totum-tv-tv-1",
        name = "A test TV",
        host = "192.0.2.7",
        port = 8766,
        protocol = DiscoveredProtocol.TOTUM_TV,
        deviceId = "tv-1",
        requiresPairing = true,
    )

    private fun TestScope.controller(playback: FakePlaybackController): NearbyDeviceController {
        tvs.keep("tv-1", "a secret")
        return NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(totumTv)),
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = DeviceSendPorts(
                CastStarts { testScheduler.currentTime },
                operations = null,
                connecting = { it },
                settleHandOver = {},
                playsAskedFor = MutableStateFlow(0L),
                homeDevicePicks = MutableStateFlow(0L),
            ),
            tvs = tvs,
            scope = this,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            pairingFactory = { error("it is paired already") },
        )
    }

    @Test
    fun `a TV paired before the question is asked about once, and then connected to`() = runTest {
        val playback = FakePlaybackController()
        val controller = controller(playback)

        controller.connect(totumTv)
        advanceUntilIdle()
        assertEquals(NearbyPairingUiState.WhoseTv(totumTv), controller.pairingState.value)
        assertEquals("nothing is sent yet", 0, playback.nearbyConnects.size)
        controller.answerWhoseTv(StayChoice.MINE)
        advanceUntilIdle()
        assertNull(controller.pairingState.value)
        controller.connect(totumTv)
        advanceUntilIdle()

        assertNull("not asked again", controller.pairingState.value)
        assertEquals(StayChoice.MINE, tvs.choiceFor("tv-1"))
        assertNull("the TV has not heard it yet", tvs.stayOf("tv-1"))
        assertEquals(2, playback.nearbyConnects.size)
    }

    @Test
    fun `not now plays as before, changes nothing, and is asked again the next time`() = runTest {
        val playback = FakePlaybackController()
        val controller = controller(playback)

        controller.connect(totumTv)
        advanceUntilIdle()
        controller.answerWhoseTv(null)
        advanceUntilIdle()

        assertEquals(listOf(totumTv), playback.nearbyConnects.map { it.first })
        assertNull(tvs.choiceFor("tv-1"))
        assertEquals("a secret", tvs.secretFor("tv-1"))
        controller.connect(totumTv)
        advanceUntilIdle()
        assertEquals(NearbyPairingUiState.WhoseTv(totumTv), controller.pairingState.value)
        controller.cancelPairing()
    }
}
