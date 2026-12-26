package com.dewijones92.totum.kids

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceOfTheGamesTest {
    private val phone = object : PhoneSound {
        var asked = 0
        var grants = true
        var held = false
        lateinit var changed: (SoundChange) -> Unit

        override fun ask(changed: (SoundChange) -> Unit): Boolean {
            asked++
            this.changed = changed
            held = grants
            return grants
        }

        override fun giveBack() {
            held = false
        }
    }
    private val inner = SilentKidsVoice()
    private var ringing = false
    private val voice = VoiceOfTheGames(inner, phone, { ringing })
    private val dog = listOf(Clip(WordId("dog"), Language.WELSH))

    @Test
    fun `opening the games asks for the sound once, and closing them gives it back`() {
        voice.open()
        voice.say(dog)
        voice.say(dog)
        assertEquals(1, phone.asked)
        assertEquals(2, inner.said.size)
        voice.close()
        assertTrue(!phone.held)
    }

    @Test
    fun `while an alarm rings the games say nothing and ask for nothing`() {
        ringing = true
        voice.open()
        voice.say(dog)
        voice.squeak(ShortArray(1))
        assertEquals(0, phone.asked)
        assertEquals(0, inner.said.size)
        assertEquals("Mango is quiet too", 0, inner.squeaks)
        ringing = false
        voice.say(dog)
        assertEquals(1, inner.said.size)
    }

    @Test
    fun `something that sounds for a while is let finish, without asking again`() {
        voice.open()
        phone.changed(SoundChange.LOST_FOR_A_WHILE)
        voice.say(dog)
        assertEquals(0, inner.said.size)
        assertEquals(1, phone.asked)
        phone.changed(SoundChange.OURS_AGAIN)
        voice.say(dog)
        assertEquals(1, inner.said.size)
    }

    @Test
    fun `an app that took the sound for good is asked to pause again at the next touch`() {
        voice.open()
        phone.changed(SoundChange.LOST)
        voice.say(dog)
        assertEquals(2, phone.asked)
        assertEquals(1, inner.said.size)
    }

    @Test
    fun `a refusal, as in a phone call, keeps the games quiet`() {
        phone.grants = false
        voice.open()
        voice.say(dog)
        assertEquals(0, inner.said.size)
    }

    @Test
    fun `an alarm that begins while the games speak stops them`() = runBlocking {
        val alarms = MutableStateFlow(false)
        val games = VoiceOfTheGames(inner, phone, { alarms.value }, alarms)
        val hushing = launch { games.hushForAlarms() }
        games.open()
        games.say(dog + dog)
        yield()
        assertEquals(0, inner.stops)
        alarms.value = true
        yield()
        assertEquals(1, inner.stops)
        games.say(dog)
        assertEquals("nothing is said while it rings", 1, inner.said.size)
        hushing.cancel()
    }

    @Test
    fun `the sound before a word goes with the word, and both are kept back while the games are quiet`() {
        val crack = Noise.CRACK.sound
        voice.open()
        voice.say(dog, after = crack)
        assertEquals(listOf(crack), inner.before)
        phone.changed(SoundChange.LOST_FOR_A_WHILE)
        voice.say(dog, after = crack)
        assertEquals(1, inner.before.size)
    }

    @Test
    fun `the tune keeps quiet with the words, and comes back when the games may sound again`() {
        val tune = ShortArray(1)
        voice.open()
        voice.hums(tune)
        assertSame(tune, inner.hummed)
        phone.changed(SoundChange.LOST_FOR_A_WHILE)
        assertNull(inner.hummed)
        phone.changed(SoundChange.OURS_AGAIN)
        assertSame(tune, inner.hummed)
        voice.close()
        assertNull(inner.hummed)
    }

    @Test
    fun `an alarm stops the tune, and the first word after it brings the tune back`() = runBlocking {
        val alarms = MutableStateFlow(false)
        val games = VoiceOfTheGames(inner, phone, { alarms.value }, alarms)
        val hushing = launch { games.hushForAlarms() }
        val tune = ShortArray(1)
        games.open()
        games.hums(tune)
        yield()
        alarms.value = true
        yield()
        assertNull(inner.hummed)
        games.hums(tune)
        assertNull("no tune begins while it rings", inner.hummed)
        alarms.value = false
        games.say(dog)
        assertSame(tune, inner.hummed)
        hushing.cancel()
    }

    @Test
    fun `a short prompt of another app does not make the games quiet`() {
        voice.open()
        phone.changed(SoundChange.SPOKEN_OVER)
        voice.say(dog)
        assertEquals(0, inner.stops)
        assertEquals(1, inner.said.size)
        assertEquals(1, phone.asked)
    }
}
