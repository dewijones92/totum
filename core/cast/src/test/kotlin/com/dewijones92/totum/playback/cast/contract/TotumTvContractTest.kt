package com.dewijones92.totum.playback.cast.contract

import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.tv.TotumTvControl
import com.dewijones92.totum.playback.cast.tv.TvBesideAPhone
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvKey

class TotumTvContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = TotumTvControl::class.java
    override fun newBench(): CastBench = TotumTvBench(TvBesideAPhone())
}

private class TotumTvBench(private val home: TvBesideAPhone) : CastBench {
    init {
        home.pair()
    }

    private val tv = home.player

    override val control: CastControl = home.control()
    override val placeMs: Long get() = tv.state.positionMs
    override val playing: Boolean get() = tv.state.playing
    override val volume: Int get() = tv.state.volumePercent ?: FULL
    override val saidToBeAFilm: Boolean? get() = null

    override fun look() = Unit

    override fun playsAt(positionMs: Long) = tv.becomes(tv.state.copy(positionMs = positionMs))

    override fun pausedByItsOwnRemote() {
        home.receiver.press(TvKey.PAUSE)
    }

    override fun finishes() = tv.becomes(tv.state.copy(playing = false, ended = true))

    override fun refusesWhatComes() {
        tv.refuses = TvFailure(TvFailure.Kind.PICTURE, "HEVC 2160p")
    }

    override fun goesAway() = home.receiver.stop()

    override fun comesBack() = home.startsAgain()

    override fun close() {
        control.release()
        home.close()
    }

    private companion object {
        const val FULL = 100
    }
}
