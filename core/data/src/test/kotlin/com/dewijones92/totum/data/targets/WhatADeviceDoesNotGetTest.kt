package com.dewijones92.totum.data.targets

import com.dewijones92.totum.domain.sending.Captions
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.Shape
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.domain.sending.Without
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatADeviceDoesNotGetTest {

    private val made = Part.Sent(Shape("AAC"), Made.Converted(Shape("MP3"), Why(Reason.BOOST_IS_ON)))
    private val talk = Sending(to = Receiver("Plain TV", SendWay.DLNA), picture = Part.NotThere, sound = made)

    private fun by(way: SendWay) = talk.copy(to = talk.to.copy(way = way))

    private fun Sending.whyNot(feature: PlayerFeature, speed: Float = 1f) =
        gives(feature, Asked(speed, ofThePi = false)).whyNot

    @Test
    fun `a speed is only told to be there where the way carries it`() {
        val refused = SendWay.entries.associateWith { by(it).whyNot(PlayerFeature.SPEED, speed = 1.5f) }

        assertEquals(
            setOf(SendWay.DLNA, SendWay.AIRPLAY, SendWay.KODI, SendWay.JELLYFIN, SendWay.SPEAKER),
            refused.filterValues { it == Unavailable.NOT_OFFERED_BY_DEVICE }.keys,
        )
        val cast = by(SendWay.CHROMECAST)
        assertNull(cast.whyNot(PlayerFeature.SPEED, speed = 2f))
        assertEquals(Unavailable.NOT_THAT_SPEED, cast.whyNot(PlayerFeature.SPEED, speed = 3f))
        assertNull(by(SendWay.TOTUM_TV).whyNot(PlayerFeature.SPEED, speed = 3f))
    }

    @Test
    fun `silences are cut only in a sound that this phone makes, and not beside a picture`() {
        fun silences(sending: Sending) = sending.whyNot(PlayerFeature.SKIP_SILENCE)

        assertNull(silences(talk))
        assertEquals(Unavailable.PLAYS_THE_PICTURE, silences(talk.copy(picture = Part.Sent(Shape("AVC")))))
        val original = talk.copy(sound = Part.Sent(Shape("MP3"), Made.AsItIs))
        assertEquals(Unavailable.GETS_THE_ORIGINAL, silences(original))
        assertEquals(Unavailable.MADE_AT_HOME, silences(talk.copy(from = ComesFrom.PI)))
        val ofThePi = talk.copy(from = ComesFrom.PI).gives(PlayerFeature.SKIP_SILENCE, Asked(1f, ofThePi = true))
        assertEquals("a player of the Pi has a setting of its own", WhatIsGiven.Given, ofThePi)
        assertNull("nothing is known yet", silences(Sending(to = Receiver("Plain TV"))))
    }

    @Test
    fun `the boost is not there when it is told to be left out`() {
        val without = listOf(Without(Extra.BOOST, Why(Reason.THE_ORIGINAL_IS_SENT)))

        assertNull(talk.whyNot(PlayerFeature.BOOST))
        assertEquals(
            Unavailable.GETS_THE_ORIGINAL,
            talk.copy(without = without).whyNot(PlayerFeature.BOOST),
        )
    }

    @Test
    fun `captions are there only when they were sent, and where there is a picture to show them on`() {
        fun captions(sending: Sending) = sending.whyNot(PlayerFeature.CAPTIONS)
        val film = talk.copy(picture = Part.Sent(Shape("AVC")))
        val without = listOf(Without(Extra.CAPTIONS, Why(Reason.THE_ORIGINAL_IS_SENT)))

        assertNull(captions(film))
        assertEquals(Unavailable.CAPTIONS_ARE_NOT_SENT, captions(film.copy(without = without)))
        assertNull("the boost says nothing about them", captions(film.copy(without = listOf(Without(Extra.BOOST)))))
        val listening = film.copy(picture = Part.LeftOut(Why(Reason.ONLY_SOUND_WAS_ASKED_FOR)))
        assertEquals(Unavailable.PLAYS_ONLY_THE_SOUND, captions(listening))
        assertNull("nothing is known yet", captions(Sending(to = Receiver("Plain TV"))))
    }

    @Test
    fun `only the app on the TV shows no captions`() {
        val without = SendWay.entries.filter { by(it).whyNot(PlayerFeature.CAPTIONS) != null }

        assertEquals(listOf(SendWay.TOTUM_TV), without)
    }

    @Test
    fun `sound is only said to be made into stereo when it was made anew`() {
        val stereo = Shape("AAC", channels = 2)
        fun sent(what: Shape, made: Made) = talk.copy(sound = Part.Sent(what, made)).soundIsMadeIntoStereo
        val converted = Made.Converted(Shape("AC-3"), Why(Reason.NEARLY_EVERY_DEVICE_PLAYS_IT))

        assertTrue(sent(stereo, converted))
        assertFalse(sent(stereo, Made.AsItIs))
        assertFalse(sent(stereo.copy(channels = 1), converted))
    }

    @Test
    fun `over AirPlay it is not sure that captions are shown, until the TV asks for their words`() {
        val given = SendWay.entries.map { by(it).copy(captions = Captions("cy")) }

        assertEquals(listOf(SendWay.AIRPLAY), given.filter { it.mayNotShowCaptions }.map { it.to.way })
        assertFalse(by(SendWay.AIRPLAY).copy(captions = Captions("cy", fetched = true)).mayNotShowCaptions)
        assertFalse("none were sent", by(SendWay.AIRPLAY).mayNotShowCaptions)
    }
}
