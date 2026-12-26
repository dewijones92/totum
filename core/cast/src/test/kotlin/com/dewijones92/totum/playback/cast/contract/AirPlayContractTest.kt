package com.dewijones92.totum.playback.cast.contract

import com.dewijones92.totum.playback.cast.airplay.AirPlayControl
import com.dewijones92.totum.playback.cast.airplay.AirPlayPairingSession
import com.dewijones92.totum.playback.cast.airplay.FakeAirPlayServer
import com.dewijones92.totum.playback.cast.control.CastControl

class AirPlayOneContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = AirPlayControl::class.java
    override fun newBench(): CastBench = AirPlayBench(FakeAirPlayServer(v2Only = false))
}

class AirPlayTwoContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = AirPlayControl::class.java
    override fun newBench(): CastBench = AirPlayBench(FakeAirPlayServer(v2Only = true))
}

private class AirPlayBench(private val tv: FakeAirPlayServer) : CastBench {
    private val credentials = if (tv.v2Only) {
        AirPlayPairingSession(HOST, tv.port).use { pairing ->
            pairing.begin()
            pairing.finish(tv.pin)
        }
    } else {
        null
    }

    private val airPlay = AirPlayControl(
        host = HOST,
        label = "TV",
        port = tv.port,
        features = tv.features,
        deviceId = tv.deviceId,
        credentialsProvider = { credentials },
        polls = false,
    )

    override val control: CastControl get() = airPlay
    override val placeMs: Long get() = tv.positionMs
    override val playing: Boolean get() = tv.rate > 0.0
    override val volume: Int get() = OWN_VOLUME
    override val saidToBeAFilm: Boolean? get() = null

    override fun look() = airPlay.pollOnce()

    override fun playsAt(positionMs: Long) {
        tv.positionMs = positionMs
    }

    override fun pausedByItsOwnRemote() {
        tv.playbackState = "paused"
        tv.rate = 0.0
    }

    override fun finishes() {
        if (tv.v2Only) {
            tv.pushEvent(mapOf("type" to "notification", "name" to "itemPlayedToEnd"))
        } else {
            tv.v1Ended = true
        }
    }

    override fun refusesWhatComes() {
        tv.refusesItems = true
    }

    override fun goesAway() {
        tv.away = true
    }

    override fun comesBack() {
        tv.positionMs = 0
        tv.away = false
    }

    override fun close() {
        airPlay.release()
        tv.close()
    }

    private companion object {
        const val HOST = "127.0.0.1"
        const val OWN_VOLUME = 50
    }
}
