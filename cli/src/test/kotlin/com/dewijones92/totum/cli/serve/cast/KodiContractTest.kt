package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.playback.cast.contract.CastBench
import com.dewijones92.totum.playback.cast.contract.CastControlContract
import com.dewijones92.totum.playback.cast.control.CastControl

class KodiContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = KodiControl::class.java
    override fun newBench(): CastBench = KodiBench { it }
}

class FirstReachableContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = FirstReachableControl::class.java
    override fun newBench(): CastBench = KodiBench { FirstReachableControl("TV", listOf(CastProtocol.KODI to it)) }
}

private class KodiBench(reachedThrough: (CastControl) -> CastControl) : CastBench {
    private val tv = FakeKodi().apply { movesItsPlace = true }
    private val kodi = KodiControl(
        tv.address,
        "TV",
        JdkKodiRpc(kodiEndpoint(tv.address), KodiCredentials.fromFile(tv.credentialsFile())),
        polls = false,
    )

    override val control: CastControl = reachedThrough(kodi)
    override val placeMs: Long get() = tv.timeMs
    override val playing: Boolean get() = tv.playing && tv.speed != 0
    override val volume: Int get() = tv.volume
    override val saidToBeAFilm: Boolean? get() = null

    override fun look() = kodi.poll()

    override fun playsAt(positionMs: Long) {
        tv.timeMs = positionMs
    }

    override fun pausedByItsOwnRemote() {
        tv.speed = 0
    }

    override fun finishes() {
        tv.playing = false
    }

    override fun refusesWhatComes() {
        tv.refuse = setOf("Player.Open")
    }

    override fun goesAway() {
        tv.down = true
    }

    override fun comesBack() {
        tv.down = false
    }

    override fun close() {
        kodi.stop()
        tv.close()
    }
}
