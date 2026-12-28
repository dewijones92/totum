package com.dewijones92.totum.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AvoidedDecodersTest {
    private val avoided = AvoidedDecoders()

    @Test
    fun `a decoder is new to the list only once, so that trying again comes to an end`() {
        assertTrue(avoided.avoid("video/hevc", "a decoder"))
        assertFalse(avoided.avoid("video/hevc", "a decoder"))
        assertTrue(avoided.avoid("video/hevc", "another decoder"))
    }

    @Test
    fun `it is avoided for the kind it failed with, and for no other`() {
        avoided.avoid("audio/ac3", AvoidedDecoders.PASSED_ON)

        assertTrue(avoided.avoids("audio/ac3", AvoidedDecoders.PASSED_ON))
        assertFalse(avoided.avoids("audio/eac3", AvoidedDecoders.PASSED_ON))
        assertFalse(avoided.avoids("audio/ac3", "a decoder"))
        assertTrue(avoided.avoidsAnyFor("audio/ac3"))
        assertFalse(avoided.avoidsAnyFor("audio/eac3"))
        assertFalse(avoided.avoidsAnyFor(null))
    }

    @Test
    fun `the next film tries the picture decoders again, because it may have been the film, and not the sound ones`() {
        avoided.avoid("video/hevc", "a decoder")
        avoided.avoid("audio/eac3", "a decoder")

        avoided.aNewLoad()

        assertFalse(avoided.avoids("video/hevc", "a decoder"))
        assertTrue(avoided.avoids("audio/eac3", "a decoder"))
    }
}
