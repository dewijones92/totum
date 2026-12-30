package com.dewijones92.totum.tv

import org.junit.Assert.assertEquals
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
        assertTrue(avoided.avoidsAnyFor(listOf("audio/ac3")))
        assertFalse(avoided.avoidsAnyFor(listOf("audio/eac3")))
        assertFalse(avoided.avoidsAnyFor(emptyList()))
    }

    @Test
    fun `a decoder found under another kind than the film's is avoided under the kind it was found under`() {
        val film = listOf("video/dolby-vision", "video/hevc")
        avoided.opens("video/hevc", "a silent decoder")
        avoided.opens("audio/eac3", "a sound decoder")

        val (kind, decoder) = avoided.openedForThePicture!!
        assertTrue(avoided.avoid(kind, decoder))

        assertTrue(avoided.avoids("video/hevc", "a silent decoder"))
        assertFalse("the next one is still there to try", avoided.avoids("video/hevc", "another decoder"))
        assertTrue("it stopped, it is not missing", avoided.avoidsAnyFor(film))
    }

    @Test
    fun `a decoder that is kept for the next film is still the one that is open`() {
        avoided.opens("video/hevc", "a decoder")

        avoided.aNewLoad()

        assertEquals("video/hevc" to "a decoder", avoided.openedForThePicture)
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
