package com.dewijones92.totum.playback

import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@UnstableApi
@RunWith(AndroidJUnit4::class)
class DolbyAndDtsPlayThroughTheBundledDecoderTest {

    private fun assertPlaysInFfmpeg(asset: String) {
        val played = PlayedAsset.toTheEnd(asset)

        assertEquals("$asset: $played", null, played.error)
        assertTrue("$asset never ended: $played", played.ended)
        assertTrue("$asset not decoded by FFmpeg: $played", played.sound.decoder.orEmpty().startsWith("ffmpeg"))
        assertTrue(
            "$asset no sound came out: $played",
            played.sound.buffers > 0 && played.positionMs >= PLAYED_TO_MS,
        )
    }

    @Test
    fun aDolbyDigitalTonePlaysInFfmpeg() = assertPlaysInFfmpeg("tone-ac3.mka")

    @Test
    fun aDolbyDigitalPlusTonePlaysInFfmpeg() = assertPlaysInFfmpeg("tone-eac3.mka")

    @Test
    fun aDtsTonePlaysInFfmpeg() = assertPlaysInFfmpeg("tone-dts.mka")

    @Test
    fun aTrueHdTonePlaysInFfmpeg() = assertPlaysInFfmpeg("tone-truehd.mka")

    private companion object {
        const val PLAYED_TO_MS = 1_800L
    }
}
