package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.playback.cast.contract.CastBench
import com.dewijones92.totum.playback.cast.contract.CastControlContract
import com.dewijones92.totum.playback.cast.contract.CastPromise
import com.dewijones92.totum.playback.cast.contract.ScreenBench
import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.tv.TvFailure
import java.nio.file.Files

class FarTvContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = FarTvControl::class.java

    override val gaps = mapOf(CastPromise.A_FILM_IS_CALLED_A_FILM to "a far TV gets only the sound of a film for now")

    override fun newBench(): CastBench {
        var now = 1_000L
        val file = Files.createTempDirectory("far-tvs").resolve("far-tvs.json").toFile()
        val tvs = FarTvs(file, { now }, pollWaitMs = 0)
        val control = FarTvControl(ScreenBench.ID, tvs)
        val refusal = TvFailure(TvFailure.Kind.SOUND, "a sound no TV knows").onTheWire()
        return ScreenBench(tvs.link, control, tvs::sweep, refusal, FarTvs.GONE_AFTER_MS + 1) { now += it }
    }
}
