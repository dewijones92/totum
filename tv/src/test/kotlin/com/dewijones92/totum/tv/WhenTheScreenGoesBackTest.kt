package com.dewijones92.totum.tv

import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import com.dewijones92.totum.playback.cast.tv.TvPlayerNow
import com.dewijones92.totum.playback.cast.tv.dlna.Sender
import org.junit.Assert.assertEquals
import org.junit.Test

class WhenTheScreenGoesBackTest {
    private fun playing(now: TvPlayerNow, coming: Boolean = false) =
        TvFace.Playing("A phone", "A film", null, now, coming)

    @Test
    fun `at once when the phone lets go`() {
        assertEquals(0L, restsAfterMs(TvFace.Waiting("A TV", 1)))
    }

    @Test
    fun `half a minute after an end or a failure`() {
        assertEquals(30_000L, restsAfterMs(playing(TvPlayerNow(ended = true))))
        assertEquals(30_000L, restsAfterMs(playing(TvPlayerNow(failure = TvFailure(TvFailure.Kind.OTHER)))))
        assertEquals(30_000L, restsAfterMs(TvFace.Ready("A phone")))
    }

    @Test
    fun `not while the phone is still choosing or looking up the next one`() {
        assertEquals(null, restsAfterMs(playing(TvPlayerNow(ended = true), coming = true)))
        assertEquals(null, restsAfterMs(TvFace.Ready("A phone", coming = true)))
    }

    @Test
    fun `not while the TV asks whether a device may play here`() {
        assertEquals(null, restsAfterMs(TvFace.Asking(Sender("10.0.0.5", "A laptop"))))
    }

    @Test
    fun `not while something plays, is paused, or a PIN is shown`() {
        assertEquals(null, restsAfterMs(playing(TvPlayerNow(playing = true))))
        assertEquals(null, restsAfterMs(playing(TvPlayerNow())))
        assertEquals(null, restsAfterMs(TvFace.Pairing(TvPairingShown.Pin("246810", "A phone"))))
    }
}
