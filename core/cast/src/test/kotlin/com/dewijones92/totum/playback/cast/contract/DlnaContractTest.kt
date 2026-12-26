package com.dewijones92.totum.playback.cast.contract

import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.Didl
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.FakeRenderer
import com.dewijones92.totum.playback.cast.control.OriginalFirst
import com.dewijones92.totum.playback.cast.control.UpnpTime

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
