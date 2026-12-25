package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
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
    private val voice = VoiceOfTheGames(inner, phone) { ringing }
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
        assertEquals(0, phone.asked)
        assertEquals(0, inner.said.size)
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
}
