package com.dewijones92.totum.tv

import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.CannotPlay.Part
import com.dewijones92.totum.playback.cast.control.CannotPlay.Why
import com.dewijones92.totum.playback.cast.tv.TvFailure
import org.junit.Assert.assertEquals
import org.junit.Test

class WhatOfItPlaysTest {
    private val noPicture = CannotPlay(Part.PICTURE, Why.NO_DECODER, "video/av01")
    private val noSound = CannotPlay(Part.SOUND, Why.NO_DECODER, "audio/ac4")

    private fun picture(plays: Boolean, about: CannotPlay = noPicture) = PartOfIt(about, "AV1 1080p", plays)
    private fun sound(plays: Boolean, about: CannotPlay = noSound) = PartOfIt(about, "AC-4", plays)

    @Test
    fun `when all of it plays there is nothing to say`() = listOf(true, false).forEach { anyway ->
        val parts = listOf(picture(plays = true), sound(plays = true))

        assertEquals(WhatOfItPlays(emptyList(), null), whatOfItPlays(parts, anyway))
    }

    @Test
    fun `half of it is a refusal, with the half that is missing, so that the phone can convert it`() {
        val parts = listOf(picture(plays = true), sound(plays = false))

        val said = WhatOfItPlays(listOf(noSound), TvFailure(TvFailure.Kind.SOUND, "AC-4"))
        assertEquals(said, whatOfItPlays(parts, playWhatYouCan = false))
    }

    @Test
    fun `asked to play what it can, it plays the other half and still says what is missing`() {
        assertEquals(
            WhatOfItPlays(listOf(noPicture), null),
            whatOfItPlays(listOf(picture(plays = false), sound(plays = true)), playWhatYouCan = true),
        )
    }

    @Test
    fun `with nothing left it fails, and the picture is what it is called after`() {
        val both = whatOfItPlays(listOf(sound(plays = false), picture(plays = false)), playWhatYouCan = true)

        assertEquals(TvFailure(TvFailure.Kind.PICTURE, "AV1 1080p"), both.failure)
        assertEquals(setOf(noPicture, noSound), both.cannot.toSet())
        assertEquals(
            TvFailure(TvFailure.Kind.SOUND, "AC-4"),
            whatOfItPlays(listOf(sound(plays = false)), playWhatYouCan = true).failure,
        )
    }

    @Test
    fun `a decoder that is there and stopped is not called a missing one`() {
        val stopped = noSound.copy(why = Why.STOPPED)

        val said = whatOfItPlays(listOf(sound(plays = false, about = stopped)), playWhatYouCan = false)

        assertEquals(TvFailure.Kind.DECODER, said.failure?.kind)
    }

    @Test
    fun `what may fail is said and tried all the same`() {
        val tooDeep = CannotPlay(Part.PICTURE, Why.TOO_MUCH, "video/avc", bits = 10)
        val parts = listOf(PartOfIt(tooDeep, "H.264 10-bit", plays = true, mayFail = true), sound(plays = true))

        assertEquals(WhatOfItPlays(listOf(tooDeep), null), whatOfItPlays(parts, playWhatYouCan = false))
    }

    @Test
    fun `protected media fails as that, and nobody is asked to convert it`() {
        val parts = listOf(PartOfIt(noPicture, "HEVC", plays = false, isProtected = true), sound(plays = true))

        assertEquals(
            WhatOfItPlays(emptyList(), TvFailure(TvFailure.Kind.PROTECTED)),
            whatOfItPlays(parts, playWhatYouCan = true),
        )
    }
}
