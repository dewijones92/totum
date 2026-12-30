package com.dewijones92.totum.cast

import com.dewijones92.totum.playback.cast.airplay.AirPlayPairingSession
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PairedTvs
import com.dewijones92.totum.playback.cast.tv.RememberedTv
import com.dewijones92.totum.playback.cast.tv.StayChoice
import com.dewijones92.totum.playback.cast.tv.TotumTvControl
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvCalls

interface NearbyPairing : AutoCloseable {
    fun begin()

    /** [choice] is whose TV it is, for a Totum TV. */
    fun finish(pin: String, choice: StayChoice?): HapCredentials?
}

fun nearbyPairing(device: DiscoveredDevice, tvs: PairedTvs): NearbyPairing =
    if (device.protocol == DiscoveredProtocol.TOTUM_TV) TotumTvPairing(device, tvs) else AirPlayPairing(device)

private class AirPlayPairing(device: DiscoveredDevice) : NearbyPairing {
    private val session = AirPlayPairingSession(host = device.host, port = device.port)
    override fun begin() = session.begin()
    override fun finish(pin: String, choice: StayChoice?): HapCredentials = session.finish(pin)
    override fun close() = session.close()
}

private class TotumTvPairing(private val device: DiscoveredDevice, private val tvs: PairedTvs) : NearbyPairing {
    private val tvId = device.deviceId.orEmpty()
    private val calls = TvCalls(device.host, device.port, tvId)
    private var asked: TvCalls.PinAsked? = null

    override fun begin() {
        asked = calls.startPairing(tvs.phoneId, tvs.phoneName).orRefuse(isHeard = !device.remembered)
    }

    override fun finish(pin: String, choice: StayChoice?): HapCredentials? {
        val offer = checkNotNull(asked) { "the TV has shown no PIN yet" }
        tvs.keep(tvId, calls.finishPairing(offer, tvs.phoneId, pin, choice).orRefuse(isHeard = false), choice)
        tvs.remember(RememberedTv(tvId, device.name, device.host, device.port))
        return null
    }

    override fun close() = Unit

    private fun <T> TvAnswer<T>.orRefuse(isHeard: Boolean): T = when (this) {
        is TvAnswer.Yes -> value
        is TvAnswer.No -> throw PairingRefused(TotumTvControl.wordsFor(this))
        is TvAnswer.Silent -> throw PairingRefused(TotumTvControl.wordsFor(this, isHeard))
    }
}

private class PairingRefused(why: String) : Exception(why.replaceFirstChar(Char::uppercase))
