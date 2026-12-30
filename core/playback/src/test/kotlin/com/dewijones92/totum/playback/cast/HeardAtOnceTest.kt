package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Comes
import com.dewijones92.totum.domain.sending.NewChoice
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.playback.SilenceMode
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.Ticker
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeardAtOnceTest {

    private var clock = 0L
    private val due = mutableListOf<Pair<Long, Runnable>>()
    private val ticker = object : Ticker {
        override fun later(task: Runnable, delayMs: Long) {
            due += clock + delayMs to task
        }

        override fun cancel(task: Runnable) {
            due.removeAll { it.second === task }
        }
    }

    private var wanted = MadeWith(SoundSettings())

    /** Null until a device asked for the first piece: then it is made as it is wanted at that moment. */
    private var has: Held? = Held.MadeHere(wanted)
    private val done = mutableListOf<String>()
    private val held = object : WhatIsHeld {
        override fun of(mediaId: String) = has ?: Held.MadeHere(wanted)
        override fun wantedNow(mediaId: String) = wanted
        override fun renew(mediaId: String) {
            done += "renewed"
            has = null
        }

        override fun sameAgain(mediaId: String) {
            done += "same again"
        }
    }

    private var plays = PlaysThere("talk", wantsToPlay = true, isPlaying = true, leftMs = 600_000)
    private var isAPage = false
    private var isThePhone = false
    private var givesNoAddress = false
    private var told: Sending? = null
    private var recorder = SendingRecorder(Receiver("Plain TV")) { told = it.last() }.apply { begin("talk") }
    private val heard = HeardAtOnce(held, ::there, { recorder }, ticker) { clock }
    private val news: NewChoice? get() = told?.newChoice

    private fun there(): PlaysAndHolds? {
        val fetchAgain = { why: String -> done.add("fetched: $why").let {} }
        return PlaysAndHolds(plays, fetchAgain.takeIf { isAPage }) { startsPlaying ->
            done += "sent, plays=$startsPlaying"
            if (givesNoAddress) assertFalse("a play in the middle of it is only a play", heard.beforeItPlays())
            plays = plays.copy(wantsToPlay = startsPlaying ?: plays.wantsToPlay, isPlaying = false)
            has = when {
                givesNoAddress -> has
                has is Held.MadeAtHome -> Held.MadeAtHome(wanted)
                has is Held.AsItIs -> Held.AsItIs(wanted.caption)
                else -> null
            }
        }.takeUnless { isThePhone }
    }

    private fun chooses(boost: VolumeBoost) {
        wanted = wanted.copy(settings = SoundSettings(boost = boost))
        heard.changed("the boost is $boost now")
    }

    private fun passes(ms: Long) {
        clock += ms
        while (true) {
            val next = due.filter { it.first <= clock }.minByOrNull { it.first } ?: return
            due -= next
            next.second.run()
        }
    }

    private fun theDeviceTakesIt() = theDeviceGets(Held.MadeHere(wanted))

    /** The device has the first piece of what it was sent, whatever that was made with. */
    private fun theDeviceGets(made: Held) {
        has = made
        heard.newPieceGiven("talk")
        plays = plays.copy(isPlaying = plays.wantsToPlay)
        heard.playerSays()
    }

    private fun jumpsTo(leftMs: Long) {
        plays = plays.copy(leftMs = leftMs)
        heard.playerSays()
    }

    private val sentOnce = listOf("same again", "sent, plays=null")

    @Test
    fun `on, another level and off are each sent again, and are on their way until they are heard`() {
        for (boost in listOf(VolumeBoost.AUTO, VolumeBoost.EVEN_OUT, VolumeBoost.OFF)) {
            done.clear()
            chooses(boost)
            assertEquals("$boost", NewChoice(Comes.ON_ITS_WAY, boost = true), news)
            assertEquals("not before the taps are over", emptyList<String>(), done)

            passes(HeardAtOnce.QUIET_MS)
            assertEquals("$boost", sentOnce, done)
            assertEquals(Comes.ON_ITS_WAY, news?.comes)

            theDeviceTakesIt()
            assertNull("$boost", news)
        }
    }

    @Test
    fun `three quick taps are one sending, with the last choice`() {
        chooses(VolumeBoost.AUTO)
        passes(300)
        chooses(VolumeBoost.EVEN_OUT)
        passes(300)
        chooses(VolumeBoost.AUTO)
        passes(300)
        assertEquals(emptyList<String>(), done)

        passes(HeardAtOnce.QUIET_MS)
        passes(5_000)

        assertEquals(sentOnce, done)
    }

    @Test
    fun `a choice that is taken back sends nothing`() {
        chooses(VolumeBoost.AUTO)
        chooses(VolumeBoost.OFF)
        passes(5_000)

        assertEquals(emptyList<String>(), done)
        assertNull(news)
    }

    @Test
    fun `a paused device is sent nothing until it plays on, and then only the new sound`() {
        plays = plays.copy(wantsToPlay = false, isPlaying = false)
        chooses(VolumeBoost.AUTO)
        passes(5_000)
        assertEquals(emptyList<String>(), done)
        assertEquals(Comes.WHEN_IT_PLAYS_ON, news?.comes)

        assertTrue(heard.beforeItPlays())

        assertEquals(listOf("same again", "sent, plays=true"), done)
        assertEquals(Comes.ON_ITS_WAY, news?.comes)
        theDeviceTakesIt()
        assertNull(news)
    }

    @Test
    fun `played on where no address is given, it is sent once, and the next choice still counts`() {
        givesNoAddress = true
        plays = plays.copy(wantsToPlay = false, isPlaying = false)
        chooses(VolumeBoost.AUTO)
        passes(5_000)

        assertTrue(heard.beforeItPlays())

        assertEquals(listOf("same again", "sent, plays=true"), done)
        assertEquals(Comes.ON_ITS_WAY, news?.comes)
        chooses(VolumeBoost.EVEN_OUT)
        passes(HeardAtOnce.QUIET_MS)
        assertEquals(2, done.count { it.startsWith("sent") })
    }

    @Test
    fun `a play with nothing new to hear is only a play`() {
        plays = plays.copy(wantsToPlay = false, isPlaying = false)

        assertFalse(heard.beforeItPlays())

        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `a device that is played on with its own remote gets the new sound then`() {
        plays = plays.copy(wantsToPlay = false, isPlaying = false)
        chooses(VolumeBoost.AUTO)
        passes(5_000)

        plays = plays.copy(wantsToPlay = true, isPlaying = true)
        heard.playerSays()

        assertEquals(sentOnce, done)
    }

    @Test
    fun `in its last seconds it is left alone, and the next one has it`() {
        plays = plays.copy(leftMs = 7_000)
        chooses(VolumeBoost.AUTO)
        passes(5_000)

        assertEquals(emptyList<String>(), done)
        assertEquals(Comes.WITH_THE_NEXT_ITEM, news?.comes)
    }

    @Test
    fun `an original, a stream that is passed on and the phone itself are sent nothing`() {
        has = Held.AsItIs()
        chooses(VolumeBoost.AUTO)
        passes(5_000)
        assertNull(news)

        has = Held.MadeHere(MadeWith(SoundSettings()))
        isThePhone = true
        chooses(VolumeBoost.EVEN_OUT)
        passes(5_000)
        assertNull(news)
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `a change before the first piece is asked for comes in time by itself`() {
        has = null
        chooses(VolumeBoost.AUTO)
        passes(5_000)

        assertEquals(emptyList<String>(), done)
        assertNull(news)
    }

    @Test
    fun `a page keeps the item and fetches its sound anew, after the old pieces are gone, also while it is paused`() {
        isAPage = true
        plays = plays.copy(wantsToPlay = false, isPlaying = false)
        chooses(VolumeBoost.AUTO)
        passes(HeardAtOnce.QUIET_MS)

        assertEquals(listOf("renewed", "fetched: nothing changed for 700ms"), done)
        heard.newPieceGiven("talk")
        assertNull(news)
    }

    @Test
    fun `what the home server makes is sent again with a new address, and is there once it plays again`() {
        isAPage = true
        has = Held.MadeAtHome(wanted)
        chooses(VolumeBoost.AUTO)
        passes(HeardAtOnce.QUIET_MS)
        assertEquals(listOf("sent, plays=null"), done)

        heard.playerSays()
        assertEquals(Comes.ON_ITS_WAY, news?.comes)
        plays = plays.copy(isPlaying = true)
        heard.playerSays()

        assertNull(news)
    }

    @Test
    fun `it is there when a new piece was given and the device plays, not at the first of the two`() {
        chooses(VolumeBoost.AUTO)
        passes(HeardAtOnce.QUIET_MS)

        heard.newPieceGiven("another-item")
        heard.newPieceGiven("talk")
        assertEquals(Comes.ON_ITS_WAY, news?.comes)

        plays = plays.copy(isPlaying = true)
        heard.playerSays()
        assertNull(news)
    }

    @Test
    fun `a device that never asks for a new piece is said not to have it, and not to be waited for for ever`() {
        chooses(VolumeBoost.AUTO)
        passes(HeardAtOnce.QUIET_MS)
        passes(HeardAtOnce.TOO_LATE_MS - 1)
        assertEquals("not a moment too early", Comes.ON_ITS_WAY, news?.comes)
        passes(1)
        assertEquals(NewChoice(Comes.NOT_TAKEN, boost = true), news)
        heard.playerSays()
        assertEquals(Comes.NOT_TAKEN, news?.comes)

        theDeviceTakesIt()
        assertNull("it came after all", news)
    }

    @Test
    fun `another device that gets the same item is not said to have refused what the first one was sent`() {
        chooses(VolumeBoost.AUTO)
        passes(HeardAtOnce.QUIET_MS)
        recorder = SendingRecorder(Receiver("Another TV")) { told = it.last() }.apply { begin("talk") }

        passes(HeardAtOnce.TOO_LATE_MS)

        assertEquals("Another TV", told?.to?.name)
        assertNull(news)
    }

    @Test
    fun `once another item plays nothing is waited for`() {
        chooses(VolumeBoost.AUTO)
        passes(HeardAtOnce.QUIET_MS)
        recorder.begin("next")
        plays = plays.copy(mediaId = "next", isPlaying = true)
        heard.playerSays()

        passes(HeardAtOnce.TOO_LATE_MS)

        assertNull(told?.newChoice)
    }

    @Test
    fun `skip silences and how they are cut are sent again too, and are told on that button`() {
        val cut = MadeWith(SoundSettings(skipSilence = true), SilenceMode.SMART)
        for (choice in listOf(cut, cut.copy(silenceMode = SilenceMode.STANDARD), cut.withSilencesCut(false))) {
            done.clear()
            wanted = choice
            heard.changed("silences")
            passes(HeardAtOnce.QUIET_MS)
            assertEquals("$choice", sentOnce, done)
            assertEquals("$choice", NewChoice(Comes.ON_ITS_WAY, silences = true), news)
            theDeviceTakesIt()
            assertNull("$choice", news)
        }

        wanted = wanted.copy(silenceMode = SilenceMode.SMART)
        done.clear()
        heard.changed("how silences are cut, while none are")
        passes(5_000)
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `other captions are sent again in pieces and beside an original, and are told on their own button`() {
        for (before in listOf(Held.MadeHere(wanted), Held.AsItIs(caption = null))) {
            done.clear()
            has = before
            wanted = wanted.copy(caption = 1)
            heard.changed("captions")
            passes(HeardAtOnce.QUIET_MS)

            assertEquals("$before", "sent, plays=null", done.last())
            assertEquals("$before", NewChoice(Comes.ON_ITS_WAY, captions = true), news)
            plays = plays.copy(isPlaying = true)
            heard.newPieceGiven("talk")
            heard.playerSays()
            assertNull("$before", news)
            wanted = wanted.copy(caption = null)
        }
    }

    @Test
    fun `an original is there once it plays again, for nobody sees here what it fetches`() {
        has = Held.AsItIs(caption = 0)
        heard.changed("captions")
        passes(HeardAtOnce.QUIET_MS)
        has = Held.AsItIs(caption = null)
        heard.playerSays()
        assertEquals(Comes.ON_ITS_WAY, news?.comes)

        plays = plays.copy(isPlaying = true)
        heard.playerSays()

        assertNull(news)
    }

    @Test
    fun `a page is sent it again for its silences, because every place on its clock moves`() {
        isAPage = true
        wanted = MadeWith(SoundSettings(skipSilence = true))
        heard.changed("silences")
        passes(HeardAtOnce.QUIET_MS)

        assertEquals(sentOnce, done)
    }

    @Test
    fun `chosen in its last seconds it is sent after all once somebody jumps back`() {
        plays = plays.copy(leftMs = 7_000)
        chooses(VolumeBoost.AUTO)
        passes(5_000)

        jumpsTo(leftMs = 600_000)
        assertEquals(Comes.ON_ITS_WAY, news?.comes)
        jumpsTo(leftMs = 599_000)
        passes(HeardAtOnce.QUIET_MS)

        assertEquals(sentOnce, done)
        theDeviceTakesIt()
        assertNull(news)
    }

    @Test
    fun `paused in its last seconds, put back and played on with the remote of the TV, it is sent too`() {
        plays = plays.copy(wantsToPlay = false, isPlaying = false, leftMs = 7_000)
        chooses(VolumeBoost.AUTO)
        passes(5_000)
        assertEquals(Comes.WITH_THE_NEXT_ITEM, news?.comes)

        jumpsTo(leftMs = 600_000)
        passes(5_000)
        assertEquals(Comes.WHEN_IT_PLAYS_ON, news?.comes)
        assertEquals(emptyList<String>(), done)
        plays = plays.copy(wantsToPlay = true, isPlaying = true)
        heard.playerSays()

        assertEquals(sentOnce, done)
    }

    @Test
    fun `a place that is seen before and behind its last seconds in turn sends nothing`() {
        plays = plays.copy(leftMs = 7_900)
        chooses(VolumeBoost.AUTO)
        passes(5_000)

        repeat(5) {
            jumpsTo(leftMs = 8_100)
            jumpsTo(leftMs = 7_800)
            passes(HeardAtOnce.QUIET_MS)
        }

        assertEquals(emptyList<String>(), done)
        assertEquals(Comes.WITH_THE_NEXT_ITEM, news?.comes)
    }

    @Test
    fun `taken back while the new sending is being opened, it is sent once more and then never again`() {
        val kept = MadeWith(SoundSettings())
        val cut = MadeWith(SoundSettings(skipSilence = true))
        wanted = cut
        heard.changed("silences are cut")
        passes(HeardAtOnce.QUIET_MS)
        assertEquals(sentOnce, done)
        has = Held.MadeHere(kept)
        wanted = kept
        heard.changed("silences are kept")
        passes(HeardAtOnce.QUIET_MS)
        assertEquals("what it had until now is what is wanted again", sentOnce, done)

        theDeviceGets(Held.MadeHere(cut))
        assertEquals(NewChoice(Comes.ON_ITS_WAY, silences = true), news)
        passes(HeardAtOnce.QUIET_MS)
        assertEquals(sentOnce + sentOnce, done)

        theDeviceGets(Held.MadeHere(kept))
        passes(HeardAtOnce.TOO_LATE_MS)
        assertNull(news)
        assertEquals(sentOnce + sentOnce, done)
    }

    @Test
    fun `a device that never has what is wanted is sent it once for each choice, and not for ever`() {
        val never = Held.MadeHere(MadeWith(SoundSettings()))
        chooses(VolumeBoost.AUTO)
        passes(HeardAtOnce.QUIET_MS)
        chooses(VolumeBoost.EVEN_OUT)
        repeat(5) {
            theDeviceGets(never)
            passes(HeardAtOnce.QUIET_MS)
        }

        assertEquals(2, done.count { it.startsWith("sent") })
    }

    @Test
    fun `a choice while the item is being opened is compared once it is open`() {
        has = Held.NotYet
        wanted = MadeWith(SoundSettings(skipSilence = true))
        heard.changed("silences")
        heard.playerSays()
        passes(5_000)
        assertEquals(emptyList<String>(), done)
        assertNull(news)

        has = Held.MadeHere(MadeWith(SoundSettings()))
        heard.playerSays()
        passes(HeardAtOnce.QUIET_MS)
        heard.playerSays()

        assertEquals(sentOnce, done)
    }

    @Test
    fun `an item that is not open yet is only played, whatever the TV had of it before`() {
        has = Held.NotYet
        plays = plays.copy(wantsToPlay = false, isPlaying = false)
        chooses(VolumeBoost.AUTO)

        assertFalse(heard.beforeItPlays())

        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `a page in its last seconds has nothing left to fetch, so the next one has it`() {
        isAPage = true
        plays = plays.copy(leftMs = 5_000)
        chooses(VolumeBoost.AUTO)
        passes(5_000)

        assertEquals(emptyList<String>(), done)
        assertEquals(Comes.WITH_THE_NEXT_ITEM, news?.comes)
    }

    @Test
    fun `the last item of the queue takes its note with it, whatever that says`() {
        for (leftMs in listOf(600_000L, 5_000L)) {
            isThePhone = false
            has = Held.MadeHere(MadeWith(SoundSettings()))
            plays = PlaysThere("talk", wantsToPlay = true, isPlaying = true, leftMs = leftMs)
            chooses(VolumeBoost.AUTO)
            passes(HeardAtOnce.QUIET_MS)
            assertTrue("$leftMs", news != null)

            isThePhone = true
            heard.playerSays()

            assertNull("$leftMs", news)
        }
    }
}
