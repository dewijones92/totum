package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.playback.cast.contract.ControlsWithoutAContract
import org.junit.Assert.assertEquals
import org.junit.Test

class EveryPiControlHasAContractTest {

    @Test
    fun `every way the Pi has to a TV keeps the one contract`() {
        assertEquals(
            "these need a CastControlContract of their own",
            emptyList<String>(),
            ControlsWithoutAContract.among(KodiControl::class.java, EveryPiControlHasAContractTest::class.java),
        )
    }
}
