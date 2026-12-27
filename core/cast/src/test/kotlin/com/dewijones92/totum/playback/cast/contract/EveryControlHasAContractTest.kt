package com.dewijones92.totum.playback.cast.contract

import com.dewijones92.totum.playback.cast.control.CastControl
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.DlnaControl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EveryControlHasAContractTest {

    @Test
    fun `every way to a TV in this module keeps the one contract`() {
        assertEquals(
            "these need a CastControlContract of their own",
            emptyList<String>(),
            ControlsWithoutAContract.among(DlnaControl::class.java, EveryControlHasAContractTest::class.java),
        )
    }

    @Test
    fun `a control that nobody holds to the contract is found`() {
        val here = EveryControlHasAContractTest::class.java

        val found = ControlsWithoutAContract.among(here, here)

        assertTrue("$found", AControlNobodyTests::class.java.name in found)
    }

    private class AControlNobodyTests : CastControl {
        override var onEnded: (failed: Boolean) -> Unit = {}
        override var onLost: (reason: String) -> Unit = {}
        override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean) = Unit
        override fun pause(paused: Boolean) = Unit
        override fun seek(positionMs: Long) = Unit
        override fun volume(percent: Int) = Unit
        override fun volumePercent(): Int? = null
        override fun stop() = Unit
        override fun release() = Unit
        override fun reading(): CastReading? = null
        override suspend fun reachable(): Boolean = false
    }
}
