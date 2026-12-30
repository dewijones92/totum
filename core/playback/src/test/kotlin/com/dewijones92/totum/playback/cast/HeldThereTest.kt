package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.CaptionsChosen
import com.dewijones92.totum.playback.SilenceMode
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeldThereTest {

    private var sound: SoundGiven? = SoundGiven(isAskedFor = false, cuts = false)
    private var captions: CaptionsGiven? = null
    private val sent = object : WhatWasSent {
        override fun soundOf(mediaId: String) = sound
        override fun captionsOf(mediaId: String) = captions
        override fun renewSound(mediaId: String) = Unit
        override fun sameAgain(mediaId: String) = Unit
    }
    private var boost = VolumeBoost.OFF
    private var mode = SilenceMode.SMART
    private val silences = SilencesChosen()
    private val news = mutableListOf<String>()
    private var atMs = 0L
    private val held = HeldThere(sent, silences, { atMs }) { MadeWith(SoundSettings(boost = boost), mode) }
        .apply { onChosen = { news += it } }

    private val twoLanguages = listOf("en", "cy").map { CastSubtitleSource("https://example.com/$it.vtt", it, it) }

    /** As the server does when a device asks for its first piece. */
    private fun theDeviceAsks() {
        held.asked("talk")
        sound = sound?.copy(isAskedFor = true)
    }

    private fun changed(): WhatChanged? {
        val made = when (val has = held.of("talk")) {
            is Held.MadeHere -> has.made
            is Held.MadeAtHome -> has.made
            is Held.AsItIs -> held.wantedNow("talk").copy(caption = has.caption)
            Held.NotYet -> return null
        }
        return made.changedTo(held.wantedNow("talk"))
    }

    @Test
    fun `a boost before the first piece is in it, and one after it is not`() {
        boost = VolumeBoost.AUTO
        assertNull(changed())

        theDeviceAsks()
        assertNull(changed())
        boost = VolumeBoost.EVEN_OUT
        assertEquals(WhatChanged(boost = true), changed())
    }

    @Test
    fun `silences are settled when it is sent, so they are not there even before the first piece`() {
        silences.choose("talk", skips = true)
        assertEquals(WhatChanged(boost = false, silences = true), changed())

        sound = SoundGiven(isAskedFor = false, cuts = true)
        assertNull(changed())
        theDeviceAsks()
        mode = SilenceMode.STANDARD
        assertEquals(WhatChanged(boost = false, silences = true), changed())
    }

    @Test
    fun `what was switched for another item does not count, and beside a picture nothing is ever cut`() {
        silences.choose("song", skips = true)
        assertNull(changed())

        sound = SoundGiven(isAskedFor = true, cuts = null)
        silences.choose("talk", skips = true)
        mode = SilenceMode.STANDARD
        assertNull(changed())
    }

    @Test
    fun `the home server made it with the boost of that moment, and cuts nothing`() {
        sound = null
        silences.choose("talk", skips = true)
        held.madeAtHome("talk")
        assertNull(changed())

        boost = VolumeBoost.AUTO
        assertEquals(WhatChanged(boost = true), changed())
        held.madeHere("talk")
        assertNull("an original, or passed on", changed())
    }

    @Test
    fun `other captions count beside an original and in pieces, but only those it has`() {
        captions = CaptionsGiven(twoLanguages, "en")
        held.chooseCaptions("en")
        for (given in listOf(null, SoundGiven(isAskedFor = false, cuts = null))) {
            sound = given
            held.chooseCaptions("en")
            assertNull("$given", changed())
            held.chooseCaptions("cy")
            assertEquals("$given", WhatChanged(boost = false, captions = true), changed())
        }

        captions = CaptionsGiven(twoLanguages, null)
        held.chooseCaptions("fr")
        assertNull("none was shown, and it has no French", changed())
        captions = null
        held.chooseCaptions("cy")
        assertNull("it is told while it plays", changed())
    }

    @Test
    fun `where no captions are seen, others are not worth a new sending`() {
        captions = CaptionsGiven(twoLanguages, "en")
        held.captionsAreSeen = false
        held.chooseCaptions("cy")
        assertNull(changed())

        held.captionsAreSeen = true
        assertEquals("on the next TV they are", WhatChanged(boost = false, captions = true), changed())
    }

    @Test
    fun `an item brings the captions of the moment it was made, and the newest word about them counts`() {
        assertNull("nothing was ever said", held.captionsFor(null))

        atMs = 10
        held.chooseCaptions(null)
        val madeReady = CaptionsChosen("en", atMs = 20)
        assertEquals("the item is newer than what the player was told", "en", held.captionsFor(madeReady))
        assertEquals("and that is remembered", "en", held.captionsFor(null))

        atMs = 30
        held.chooseCaptions(null)
        assertNull("switched off after the item was made", held.captionsFor(madeReady))
        held.chooseCaptions("cy")
        assertEquals("another one since then", "cy", held.captionsFor(madeReady))
    }

    @Test
    fun `what the item brought is no news when the player is told the same, and nothing is sent for it`() {
        captions = CaptionsGiven(twoLanguages, "en")
        held.captionsFor(CaptionsChosen("en", atMs = 5))
        assertNull("before the player is told", changed())

        atMs = 6
        held.chooseCaptions("en")

        assertEquals(emptyList<String>(), news)
        assertNull(changed())
    }

    @Test
    fun `a device that shows no captions is asked to show none`() {
        held.captionsAreSeen = false
        assertNull(held.captionsFor(CaptionsChosen("en", atMs = 5)))

        held.captionsAreSeen = true
        assertEquals("the next one is", "en", held.captionsFor(null))
    }

    @Test
    fun `only another language is news`() {
        held.chooseCaptions("cy")
        held.chooseCaptions("cy")
        held.chooseCaptions(null)

        assertEquals(listOf("captions are cy now", "captions are off now"), news)
    }

    @Test
    fun `what a device had of an item before says nothing until that is opened again`() {
        theDeviceAsks()
        boost = VolumeBoost.AUTO
        held.startsAfresh("talk")
        assertEquals(Held.NotYet, held.of("talk"))
        assertTrue("only of that one", held.of("another") is Held.MadeHere)

        sound = SoundGiven(isAskedFor = false, cuts = false)
        held.opened("talk")
        assertNull(changed())

        held.startsAfresh("talk")
        held.forgetAll()
        assertTrue("another device", held.of("talk") is Held.MadeHere)
    }
}
