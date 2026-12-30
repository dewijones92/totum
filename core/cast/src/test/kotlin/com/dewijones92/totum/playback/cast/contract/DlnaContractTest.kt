package com.dewijones92.totum.playback.cast.contract

import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.Didl
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.FakeRenderer
import com.dewijones92.totum.playback.cast.control.OriginalFirst
import com.dewijones92.totum.playback.cast.control.UpnpTime
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvKey
import com.dewijones92.totum.playback.cast.tv.dlna.TvAmongOtherApps

class DlnaContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = DlnaControl::class.java
    override fun newBench(): CastBench = DlnaBench(FakeRenderer())
}

class DlnaWithoutAVolumeContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = DlnaControl::class.java
    override fun newBench(): CastBench = DlnaBench(FakeRenderer(withVolume = false))
}

class OriginalFirstContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = OriginalFirst::class.java
    override fun newBench(): CastBench = DlnaBench(FakeRenderer()) { OriginalFirst("TV", it) }
}

class DlnaToTotumTvContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = DlnaControl::class.java
    override fun newBench(): CastBench = TotumTvRendererBench()
}

private class TotumTvRendererBench : CastBench {
    private val tv = TvAmongOtherApps("127.0.0.1")
    private val port = tv.port
    private val dlna = DlnaControl(tv.address, "TV", polls = false)

    override val control: CastControl = dlna
    override val placeMs: Long get() = tv.player.state.positionMs
    override val playing: Boolean get() = tv.player.state.playing
    override val volume: Int get() = tv.player.state.volumePercent ?: 0
    override val saidToBeAFilm: Boolean? get() = null

    override fun look() = dlna.poll()

    override fun playsAt(positionMs: Long) = tv.player.becomes(tv.player.state.copy(positionMs = positionMs))

    override fun pausedByItsOwnRemote() {
        tv.receiver.press(TvKey.PAUSE)
    }

    override fun finishes() = tv.player.becomes(tv.player.state.copy(playing = false, ended = true))

    override fun refusesWhatComes() {
        tv.player.refuses = TvFailure(TvFailure.Kind.PICTURE, "HEVC 2160p")
    }

    override fun goesAway() = tv.renderer.stop()

    override fun comesBack() = check(tv.renderer.start(port) == port) { "the TV came back at another port" }

    override fun close() {
        dlna.stop()
        tv.close()
    }
}

private class DlnaBench(
    private val tv: FakeRenderer,
    reachedThrough: (CastControl) -> CastControl = { it },
) : CastBench {
    private val dlna = DlnaControl(tv.descriptionUrl, "TV", polls = false)

    override val control: CastControl = reachedThrough(dlna)
    override val placeMs: Long get() = UpnpTime.parse(tv.relTime) ?: 0
    override val playing: Boolean get() = tv.transportState == "PLAYING"
    override val volume: Int get() = tv.volume
    override val saidToBeAFilm: Boolean
        get() = Didl.VIDEO in tv.last("SetAVTransportURI").args.getValue("CurrentURIMetaData")

    override fun look() = dlna.poll()

    override fun playsAt(positionMs: Long) {
        tv.relTime = UpnpTime.format(positionMs)
    }

    override fun pausedByItsOwnRemote() {
        tv.transportState = "PAUSED_PLAYBACK"
    }

    override fun finishes() {
        tv.transportState = "STOPPED"
    }

    override fun refusesWhatComes() {
        tv.refuse = setOf("SetAVTransportURI")
    }

    override fun goesAway() {
        tv.down = true
    }

    override fun comesBack() {
        tv.down = false
        tv.relTime = UpnpTime.format(0)
    }

    override fun close() {
        dlna.stop()
        tv.close()
    }
}
