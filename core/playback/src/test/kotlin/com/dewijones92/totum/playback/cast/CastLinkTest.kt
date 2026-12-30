package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who ended a Cast session decides whether the phone goes on with it aloud (ADR 336). */
class CastLinkTest {
    private val link = CastLink().apply {
        starts()
        isBack()
    }

    @Test
    fun `a session that was ended in Totum is no loss`() {
        link.endsHere()

        assertNull(link.lost(isSuspended = false, isEnding = false))
    }

    @Test
    fun `one that the framework says is ending is no loss either`() {
        assertNull(link.lost(isSuspended = false, isEnding = true))
    }

    @Test
    fun `one that ends without either was ended on the device`() {
        assertEquals("it was ended on the device", link.lost(isSuspended = false, isEnding = false))
    }

    @Test
    fun `the end of the one before says nothing about the next`() {
        link.endsHere()
        link.starts()

        assertEquals("it was ended on the device", link.lost(isSuspended = false, isEnding = false))
    }

    @Test
    fun `a link that broke for a moment is known again when it is back`() {
        assertEquals("the link to it broke", link.lost(isSuspended = true, isEnding = false))

        assertTrue(link.isBack())
        assertFalse("once", link.isBack())
    }

    @Test
    fun `a new session after a link that broke, or after an end, is not that link`() {
        link.lost(isSuspended = true, isEnding = false)
        link.starts()
        assertFalse(link.isBack())

        link.lost(isSuspended = false, isEnding = false)
        assertFalse(link.isBack())
    }

    @Test
    fun `an item that leaves a Chromecast for another device ends that session, so it can be chosen again`() {
        var isChosen = true
        val left = LeftForAnother({ isElsewhere }, endTheSession = { isChosen = false })

        left.handedOver(wasOnAChromecast = true)
        assertTrue("back on the phone: a link that broke can come back", isChosen)
        isElsewhere = true
        left.handedOver(wasOnAChromecast = false)
        assertTrue("it was not there", isChosen)

        left.handedOver(wasOnAChromecast = true)
        assertFalse(isChosen)
    }

    private var isElsewhere = false
    private val taken = mutableListOf<OnTheTv?>()
    private val answers = mutableListOf<(OnTheTv?) -> Unit>()
    private val back = LinkIsBack({ isElsewhere }, taken::add)
    private val has = OnTheTv("episode", atMs = 160_000, isPlaying = true)

    @Test
    fun `the answer of a TV whose link is back takes the item there`() {
        back.ask(answers::add)
        assertEquals("not before it answers", emptyList<OnTheTv?>(), taken)

        answers.single()(has)

        assertEquals(listOf(has), taken)
    }

    @Test
    fun `an answer after another device was chosen takes nothing away from that one`() {
        back.ask(answers::add)
        isElsewhere = true

        answers.single()(has)

        assertEquals(emptyList<OnTheTv?>(), taken)
    }

    @Test
    fun `an answer for a link that is gone again, or was asked anew, does not count`() {
        back.ask(answers::add)
        back.isOver()
        answers.single()(has)
        assertEquals(emptyList<OnTheTv?>(), taken)

        back.ask(answers::add)
        back.ask(answers::add)
        answers[1](has)
        answers[2](null)
        assertEquals("only the last question", listOf<OnTheTv?>(null), taken)
    }
}
