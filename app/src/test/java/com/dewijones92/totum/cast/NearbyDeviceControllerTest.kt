package com.dewijones92.totum.cast

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.airplay.HapPairingException
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PairedTvsInMemory
import com.dewijones92.totum.playback.cast.tv.StayChoice
import com.dewijones92.totum.playback.cast.tv.TvStay
import com.dewijones92.totum.playback.fake.FakePlaybackController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NearbyDeviceControllerTest {

    private val tvs = PairedTvsInMemory("phone-1", "A phone")

    private val sampleCreds = HapCredentials(
        ltpk = ByteArray(32) { 0x11 },
        ltsk = ByteArray(32) { 0x22 },
        atvId = "LG-TV-1".toByteArray(),
        clientId = "TOTUM-1".toByteArray(),
    )

    private val chromecast = DiscoveredDevice(
        id = "cc-1",
        name = "Living Room",
        host = "192.168.1.10",
        port = 8009,
        protocol = DiscoveredProtocol.CHROMECAST,
        routeId = "route-living-room",
    )

    private val dlna = DiscoveredDevice(
        id = "dlna-1",
        name = "Bedroom Kodi",
        host = "192.168.1.20",
        port = 1600,
        protocol = DiscoveredProtocol.DLNA,
        descriptionUrl = "http://192.168.1.20:1600/desc.xml",
    )

    private val airplayUnpaired = DiscoveredDevice(
        id = "airplay-AA:BB",
        name = "Hotel LG TV",
        host = "192.168.1.30",
        port = 7000,
        protocol = DiscoveredProtocol.AIRPLAY,
        features = "0x7F8AD0,0xB8BCF46",
        deviceId = "AA:BB:CC:DD:EE:FF",
        requiresPairing = true,
    )

    private val totumTv = DiscoveredDevice(
        id = "totum-tv-tv-1",
        name = "A test TV",
        host = "192.168.1.40",
        port = 8766,
        protocol = DiscoveredProtocol.TOTUM_TV,
        deviceId = "tv-1",
        requiresPairing = true,
    )

    private val sampleItem = MediaItem(
        id = MediaItemId("ep-42"),
        sourceId = SourceId("feed-1"),
        title = "Great Episode",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/ep42.mp3"),
    )

    private fun TestScope.sendPorts(starts: CastStarts = CastStarts { testScheduler.currentTime }) =
        DeviceSendPorts(
            starts,
            operations = null,
            connecting = { it },
            settleHandOver = {},
            playsAskedFor = MutableStateFlow(0L),
            homeDevicePicks = MutableStateFlow(0L),
        )

    private class FakePairingHandle(
        private val onBegin: () -> Unit = {},
        private val onFinish: (String) -> HapCredentials?,
    ) : NearbyPairing {
        var begun = false
        var closed = false
        var submittedPin: String? = null
        var choice: StayChoice? = null

        override fun begin() {
            begun = true
            onBegin()
        }

        override fun finish(pin: String, choice: StayChoice?): HapCredentials? {
            submittedPin = pin
            this.choice = choice
            return onFinish(pin)
        }

        override fun close() {
            closed = true
        }
    }

    @Test
    fun `chromecast tap selects MediaRouter route directly and resets the Pi target once it is there`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scanner = EmptyNearbyScanner(listOf(chromecast))
        val playback = FakePlaybackController()
        val starts = CastStarts { testScheduler.currentTime }
        var phoneSelected = 0
        val controller = NearbyDeviceController(
            scanner = scanner,
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = { phoneSelected++ },
            playOnPhone = {},
            ports = sendPorts(starts),
            tvs = tvs,
            scope = this,
            ioDispatcher = dispatcher,
        )

        controller.connect(chromecast)
        runCurrent()
        assertEquals("a TV that may still fail changes nothing", 0, phoneSelected)
        starts.connected(Any(), "Living Room")
        advanceUntilIdle()

        assertEquals(1, phoneSelected)
        assertEquals(listOf("route-living-room"), scanner.selectedRoutes)
        assertTrue(playback.nearbyConnects.isEmpty())
    }

    @Test
    fun `dlna tap connects immediately with null credentials`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val playback = FakePlaybackController()
        val controller = NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(dlna)),
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = dispatcher,
        )

        controller.connect(dlna)
        advanceUntilIdle()

        assertEquals(1, playback.nearbyConnects.size)
        assertEquals(dlna, playback.nearbyConnects.single().first)
        assertNull(playback.nearbyConnects.single().second)
        assertTrue(playback.nearbyConnects.single().third)
    }

    @Test
    fun `unpaired AirPlay runs PIN pairing, saves credentials, and connects automatically`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val creds = InMemoryAirPlayCredentialStore()
        val playback = FakePlaybackController()
        lateinit var handle: FakePairingHandle
        val controller = NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(airplayUnpaired)),
            credentials = creds,
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = dispatcher,
            pairingFactory = {
                FakePairingHandle(onFinish = { pin ->
                    check(pin == "4829") { "unexpected pin" }
                    sampleCreds
                }).also { handle = it }
            },
        )

        val seen = mutableListOf<NearbyPairingUiState?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            controller.pairingState.collect { seen += it }
        }

        assertFalse(controller.isPaired(airplayUnpaired))
        controller.connect(airplayUnpaired)
        advanceUntilIdle()
        assertEquals(listOf(null, NearbyPairingUiState.Starting(airplayUnpaired)), seen.take(2))
        assertTrue(handle.begun)
        assertEquals(NearbyPairingUiState.AwaitingPin(airplayUnpaired), controller.pairingState.value)

        controller.submitPin(" 4829 ")
        advanceUntilIdle()

        assertTrue(handle.closed)
        assertNull(controller.pairingState.value)
        assertEquals(sampleCreds, creds.load("AA:BB:CC:DD:EE:FF"))
        assertTrue(controller.isPaired(airplayUnpaired))
        assertEquals(1, playback.nearbyConnects.size)
        assertEquals(sampleCreds, playback.nearbyConnects.single().second)
    }

    @Test
    fun `a Totum TV asks for its PIN once, and is connected to at once from then on`() = runTest {
        val playback = FakePlaybackController()
        var pinsAsked = 0
        lateinit var handle: FakePairingHandle
        val controller = NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(totumTv)),
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            pairingFactory = { device ->
                pinsAsked++
                FakePairingHandle(onFinish = {
                    tvs.keep(device.deviceId!!, "a secret", handle.choice)
                    null
                }).also { handle = it }
            },
        )
        assertFalse(controller.isPaired(totumTv))

        controller.connect(totumTv)
        advanceUntilIdle()
        assertEquals(NearbyPairingUiState.AwaitingPin(totumTv), controller.pairingState.value)
        controller.submitPin("246810", StayChoice.VISIT)
        advanceUntilIdle()
        assertNull(controller.pairingState.value)
        assertTrue(controller.isPaired(totumTv))
        assertEquals("whose it is goes with the PIN", StayChoice.VISIT, handle.choice)
        controller.connect(totumTv)
        advanceUntilIdle()

        assertEquals(1, pinsAsked)
        assertEquals(listOf(totumTv, totumTv), playback.nearbyConnects.map { it.first })
        assertNull(playback.nearbyConnects.first().second)

        tvs.forget("tv-1")
        controller.connect(totumTv)
        advanceUntilIdle()
        assertEquals("forgotten, it asks again", 2, pinsAsked)
        controller.cancelPairing()
    }

    private fun TestScope.withATvPairedBeforeTheQuestion(playback: FakePlaybackController): NearbyDeviceController {
        tvs.keep("tv-1", "a secret")
        return NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(totumTv)),
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            pairingFactory = { error("it is paired already") },
        )
    }

    @Test
    fun `a TV paired before the question is asked about once, and then connected to`() = runTest {
        val playback = FakePlaybackController()
        val controller = withATvPairedBeforeTheQuestion(playback)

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
        assertEquals(TvStay.Mine, tvs.stayOf("tv-1"))
        assertEquals(2, playback.nearbyConnects.size)
    }

    @Test
    fun `not now plays as before, changes nothing, and is asked again the next time`() = runTest {
        val playback = FakePlaybackController()
        val controller = withATvPairedBeforeTheQuestion(playback)

        controller.connect(totumTv)
        advanceUntilIdle()
        controller.answerWhoseTv(null)
        advanceUntilIdle()

        assertEquals(listOf(totumTv), playback.nearbyConnects.map { it.first })
        assertNull(tvs.stayOf("tv-1"))
        assertEquals("a secret", tvs.secretFor("tv-1"))
        controller.connect(totumTv)
        advanceUntilIdle()
        assertEquals(NearbyPairingUiState.WhoseTv(totumTv), controller.pairingState.value)
        controller.cancelPairing()
    }

    @Test
    fun `a Totum TV that is not open says what to do`() = runTest {
        val controller = NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(totumTv)),
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = FakePlaybackController(),
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        controller.connect(totumTv.copy(host = "127.0.0.1", port = 1))
        advanceUntilIdle()

        val failed = controller.pairingState.value as NearbyPairingUiState.Failed
        assertEquals("It does not answer. Open Totum TV on the TV, and try again", failed.reason)
        controller.cancelPairing()
    }

    @Test
    fun `a Totum TV is known by the id it announces, and is nothing without one`() {
        val found = AndroidNearbyScanner.totumTvFrom(
            serviceName = "A test TV",
            host = "192.168.1.40",
            port = 8766,
            attributes = mapOf("id" to "tv-1".toByteArray(), "v" to "1".toByteArray()),
        )

        assertEquals(totumTv, found)
        assertNull(AndroidNearbyScanner.totumTvFrom("A test TV", "192.168.1.40", 8766, emptyMap()))
    }

    @Test
    fun `an AirPlay device that needs a PIN gives up the device still connecting when it is tapped`() = runTest {
        val playback = tappedAfterASlowTv(airplayUnpaired)

        assertEquals("\"Hotel LG TV\" was chosen", playback.nearbyAbandons.last())
        assertEquals(listOf(dlna), playback.nearbyConnects.map { it.first })
        assertEquals(0, playback.nearbyDisconnects)
    }

    @Test
    fun `a Chromecast gives up the device still connecting when it is tapped`() = runTest {
        val playback = tappedAfterASlowTv(chromecast)

        assertEquals("\"Living Room\" was chosen", playback.nearbyAbandons.last())
        assertEquals(listOf(dlna), playback.nearbyConnects.map { it.first })
        assertEquals(0, playback.nearbyDisconnects)
    }

    private fun TestScope.tappedAfterASlowTv(second: DiscoveredDevice): FakePlaybackController {
        val playback = FakePlaybackController()
        val controller = NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(dlna, second)),
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = backgroundScope,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            pairingFactory = { FakePairingHandle(onFinish = { sampleCreds }) },
        )
        controller.connect(dlna)
        runCurrent()
        controller.connect(second)
        runCurrent()
        return playback
    }

    @Test
    fun `already paired AirPlay skips PIN dialog and connects immediately`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val creds = InMemoryAirPlayCredentialStore().apply { save("AA:BB:CC:DD:EE:FF", sampleCreds) }
        val playback = FakePlaybackController()
        var pairingStarted = false
        val controller = NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(airplayUnpaired)),
            credentials = creds,
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = dispatcher,
            pairingFactory = {
                pairingStarted = true
                error("should not pair when already paired")
            },
        )

        assertTrue(controller.isPaired(airplayUnpaired))
        controller.connect(airplayUnpaired)
        advanceUntilIdle()

        assertFalse(pairingStarted)
        assertNull(controller.pairingState.value)
        assertEquals(1, playback.nearbyConnects.size)
        assertEquals(sampleCreds, playback.nearbyConnects.single().second)
    }

    @Test
    fun `wrong PIN surfaces Failed state, closes session, and retry succeeds cleanly`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val creds = InMemoryAirPlayCredentialStore()
        val playback = FakePlaybackController()
        val handles = mutableListOf<FakePairingHandle>()
        val controller = NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(airplayUnpaired)),
            credentials = creds,
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = dispatcher,
            pairingFactory = {
                FakePairingHandle(onFinish = { pin ->
                    if (pin != "9999") throw HapPairingException("wrong PIN")
                    sampleCreds
                }).also { handles += it }
            },
        )

        controller.connect(airplayUnpaired)
        advanceUntilIdle()

        controller.submitPin("0000")
        advanceUntilIdle()

        val failed = controller.pairingState.value as? NearbyPairingUiState.Failed
        assertNotNull(failed)
        assertEquals("wrong PIN", failed!!.reason)
        assertTrue(handles[0].closed)
        assertNull(creds.load("AA:BB:CC:DD:EE:FF"))

        controller.retryPairing()
        advanceUntilIdle()
        assertEquals(NearbyPairingUiState.AwaitingPin(airplayUnpaired), controller.pairingState.value)

        controller.submitPin("9999")
        advanceUntilIdle()
        assertNull(controller.pairingState.value)
        assertEquals(sampleCreds, creds.load("AA:BB:CC:DD:EE:FF"))
        assertEquals(1, playback.nearbyConnects.size)
    }

    @Test
    fun `cancelPairing closes open session and clears dialog state`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        lateinit var handle: FakePairingHandle
        val controller = NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(airplayUnpaired)),
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = FakePlaybackController(),
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = dispatcher,
            pairingFactory = { FakePairingHandle(onFinish = { sampleCreds }).also { handle = it } },
        )

        controller.connect(airplayUnpaired)
        advanceUntilIdle()
        assertEquals(NearbyPairingUiState.AwaitingPin(airplayUnpaired), controller.pairingState.value)

        controller.cancelPairing()
        assertNull("the dialog goes at once", controller.pairingState.value)
        advanceUntilIdle()
        assertTrue(handle.closed)
    }

    @Test
    fun `playItemOnNearby connects without auto-requesting queue item and plays chosen item`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val playback = FakePlaybackController()
        val played = mutableListOf<PlayableItem>()
        val controller = NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(dlna)),
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = { played += it },
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = dispatcher,
        )

        controller.playItemOnNearby(sampleItem, dlna)
        advanceUntilIdle()

        assertEquals(1, playback.nearbyConnects.size)
        assertFalse(
            "requestItemIfIdle must be false when playing a specific item",
            playback.nearbyConnects.single().third,
        )
        assertEquals(listOf(sampleItem.id), played.map { it.item.id })
    }

    @Test
    fun `an item for a TV that is connected already waits until the new connection to it is there`() = runTest {
        val airplay = airplayUnpaired.copy(requiresPairing = false, name = dlna.name, host = dlna.host)
        val playback = FakePlaybackController()
        val played = mutableListOf<PlayableItem>()
        val controller = NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(airplay, dlna)),
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = { played += it },
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )
        controller.connect(airplay)
        playback.nearbyAnswersAtOnce = false

        listOf(dlna, dlna).forEachIndexed { taps, device ->
            controller.playItemOnNearby(sampleItem, device)
            runCurrent()
            assertEquals("not on the connection from before", taps, played.size)

            playback.nearbyAnswers(device)
            runCurrent()
            assertEquals("once, on the new one", taps + 1, played.size)
        }
    }

    @Test
    fun `airPlayDeviceFrom skips audio-only receivers and extracts pairing flags for video receivers`() {
        val audioOnly = AndroidNearbyScanner.airPlayDeviceFrom(
            serviceName = "HomePod",
            host = "192.168.1.40",
            port = 7000,
            attributes = mapOf(
                "features" to "0x4A7FDFD4,0x3C155FDE".toByteArray(),
                "model" to "AudioAccessory5,1".toByteArray(),
            ),
        )
        assertNull(audioOnly)

        val lgTv = AndroidNearbyScanner.airPlayDeviceFrom(
            serviceName = "LG OLED",
            host = "192.168.1.219",
            port = 7000,
            attributes = mapOf(
                "features" to "0x7F8AD0,0xB8BCF46".toByteArray(),
                "model" to "OLED65C24LA".toByteArray(),
                "deviceid" to "AA:BB:CC:DD:EE:FF".toByteArray(),
                "flags" to "0x244".toByteArray(),
            ),
        )
        assertNotNull(lgTv)
        assertEquals(DiscoveredProtocol.AIRPLAY, lgTv!!.protocol)
        assertEquals("OLED65C24LA", lgTv.model)
        assertEquals("AA:BB:CC:DD:EE:FF", lgTv.deviceId)
        assertTrue(lgTv.requiresPairing)
    }

    @Test
    fun `vpnBlockingLan reflects scanner state for loud VPN warnings`() = runTest {
        val scanner = EmptyNearbyScanner(initial = listOf(chromecast), initialVpnBlocking = true)
        val controller = NearbyDeviceController(
            scanner = scanner,
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = FakePlaybackController(),
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        assertTrue(controller.vpnBlockingLan.value)
        scanner.mutableVpnBlockingLan.value = false
        assertFalse(controller.vpnBlockingLan.value)
    }

    @Test
    fun `vpnActive reflects scanner VPN state independently of LAN route blocking`() = runTest {
        val scanner = EmptyNearbyScanner(
            initial = listOf(dlna),
            initialVpnBlocking = false,
            initialVpnActive = true,
        )
        val controller = NearbyDeviceController(
            scanner = scanner,
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = FakePlaybackController(),
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

        assertFalse(controller.vpnBlockingLan.value)
        assertTrue(controller.vpnActive.value)
        scanner.mutableVpnActive.value = false
        assertFalse(controller.vpnActive.value)
    }

    @Test
    fun `home Target host IP deduplicates renamed Chromecast and AirPlay entries on same TV`() {
        val homeTarget = com.dewijones92.totum.data.targets.Target(
            id = "lg-tv",
            label = "LG TV",
            kind = com.dewijones92.totum.data.targets.TargetKind.TV,
            host = "192.168.0.219",
        )
        val discovered = listOf(
            chromecast.copy(name = "[LG] webOS TV OLED65C24LA", host = "192.168.0.219"),
            airplayUnpaired.copy(name = "[LG] webOS TV OLED65C24LA", host = "192.168.0.219"),
            dlna.copy(name = "Guest Kodi", host = "192.168.0.55"),
        )
        val merged = com.dewijones92.totum.playback.cast.discovery.NearbyDeduplicator.deduplicate(
            discovered = discovered,
            configuredHomeHosts = setOfNotNull(homeTarget.host),
            configuredHomeLabels = setOf(homeTarget.label),
        )
        assertEquals(listOf("Guest Kodi"), merged.map { it.name })
    }

    @Test
    fun `tapping multi-protocol device opens chooser and choosing an option connects via that protocol`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val multi = chromecast.copy(
            name = "Hotel LG TV",
            alternatives = listOf(airplayUnpaired, dlna.copy(name = "Hotel LG TV")),
        )
        val scanner = EmptyNearbyScanner(listOf(multi))
        val playback = FakePlaybackController()
        val played = mutableListOf<PlayableItem>()
        val controller = NearbyDeviceController(
            scanner = scanner,
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = { played += it },
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = dispatcher,
        )

        controller.playItemOnNearby(sampleItem, multi)
        advanceUntilIdle()

        val choice = controller.protocolChoiceState.value
        assertNotNull(choice)
        assertEquals(
            listOf(DiscoveredProtocol.CHROMECAST, DiscoveredProtocol.AIRPLAY, DiscoveredProtocol.DLNA),
            choice!!.options.map { it.protocol },
        )
        assertTrue(playback.nearbyConnects.isEmpty())
        assertTrue(scanner.selectedRoutes.isEmpty())

        controller.chooseProtocol(choice.options[2])
        advanceUntilIdle()

        assertNull(controller.protocolChoiceState.value)
        assertEquals(1, playback.nearbyConnects.size)
        assertEquals(DiscoveredProtocol.DLNA, playback.nearbyConnects.single().first.protocol)
        assertEquals(listOf(sampleItem.id), played.map { it.item.id })
    }

    @Test
    fun `dismissing multi-protocol chooser clears state without connecting`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val multi = chromecast.copy(alternatives = listOf(dlna))
        val playback = FakePlaybackController()
        val controller = NearbyDeviceController(
            scanner = EmptyNearbyScanner(listOf(multi)),
            credentials = InMemoryAirPlayCredentialStore(),
            playbackController = playback,
            selectPhoneTarget = {},
            playOnPhone = {},
            ports = sendPorts(),
            tvs = tvs,
            scope = this,
            ioDispatcher = dispatcher,
        )

        controller.connect(multi)
        assertNotNull(controller.protocolChoiceState.value)
        assertEquals("the device still connecting is given up as the chooser opens", 1, playback.nearbyAbandons.size)

        controller.dismissProtocolChoice()
        assertNull(controller.protocolChoiceState.value)
        assertTrue(playback.nearbyConnects.isEmpty())
    }
}
