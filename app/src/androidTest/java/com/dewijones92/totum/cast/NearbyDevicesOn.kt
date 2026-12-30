package com.dewijones92.totum.cast

import com.dewijones92.totum.playback.cast.tv.PairedTvsInMemory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow

internal fun nearbyDevicesOn(scanner: NearbyScanner, scope: CoroutineScope) = NearbyDeviceController(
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
