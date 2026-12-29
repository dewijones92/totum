package com.dewijones92.totum.kids

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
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
    fun `whether something still sounds is told on`() {
        inner.sounding.value = true
        assertTrue(voice.sounding.value)
        inner.sounding.value = false
        assertTrue(!voice.sounding.value)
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

    private val music = object : KidsMusic {
        val told = mutableListOf<String>()

        override fun play(tune: Tune) {
            told += "plays ${tune.name}"
        }

        override fun under(words: Boolean) {
            told += if (words) "under" else "up"
        }

        override fun stop() {
            told += "stops"
        }
    }

    @Test
    fun `the tune stops for an alarm and comes back after it`() = runBlocking {
        val alarms = MutableStateFlow(false)
        val games = VoiceOfTheGames(inner, phone, { alarms.value }, alarms, music)
        val hushing = launch { games.hushForAlarms() }
        games.open()
        games.plays(Tune.MAP)
        yield()
        music.told.clear()
        alarms.value = true
        yield()
        assertEquals(listOf("stops"), music.told)
        games.plays(Tune.BIRTHDAY)
        assertEquals("a tune begins under the alarm", listOf("stops"), music.told)
        alarms.value = false
        yield()
        assertEquals(listOf("stops", "plays BIRTHDAY"), music.told)
        hushing.cancel()
    }

    @Test
    fun `the tune waits while something else sounds, and closing the games ends it for good`() {
        val games = VoiceOfTheGames(inner, phone, { ringing }, music = music)
        games.open()
        games.plays(Tune.MAP)
        phone.changed(SoundChange.LOST_FOR_A_WHILE)
        phone.changed(SoundChange.OURS_AGAIN)
        assertEquals(listOf("plays MAP", "stops", "plays MAP"), music.told)
        games.close()
        music.told.clear()
        phone.changed(SoundChange.OURS_AGAIN)
        assertEquals("a tune after the games were closed", emptyList<String>(), music.told)
    }

    @Test
    fun `the tune steps back while a word is said`() = runBlocking {
        val games = VoiceOfTheGames(inner, phone, { false }, music = music)
        val watching = launch { games.keepsMusicUnder() }
        yield()
        inner.saying.value = dog.single()
        yield()
        inner.saying.value = null
        yield()
        assertEquals(listOf("up", "under", "up"), music.told)
        watching.cancel()
    }

    @Test
    fun `off the screen everything is silent at once, and back on it the tune and the words go on`() {
        val games = VoiceOfTheGames(inner, phone, { false }, music = music)
        games.open()
        games.plays(Tune.MAP)
        games.leaves()
        assertEquals("the word goes on", 1, inner.stops)
        games.say(dog)
        games.squeak(ShortArray(1))
        assertEquals("something is said off the screen", 0, inner.said.size)
        assertEquals("a squeak off the screen", 0, inner.squeaks)
        games.returns()
        games.say(dog)
        assertEquals(1, inner.said.size)
        assertEquals(listOf("plays MAP", "stops", "plays MAP"), music.told)
    }

    @Test
    fun `games that were left off the screen speak when they are opened again`() {
        val games = VoiceOfTheGames(inner, phone, { false }, music = music)
        games.leaves()
        games.open()
        games.say(dog)
        assertEquals(1, inner.said.size)
    }
}
