package com.dewijones92.totum.kids

import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundsInTurnTest {
    private class Sound(val name: String)

    private val started = mutableListOf<Sound>()
    private val ended = mutableListOf<String>()
    private val broken = mutableSetOf<String>()
    private val saying = MutableStateFlow<Clip?>(null)
    private val sounding = MutableStateFlow(false)
    private val turns = SoundsInTurn(
        word = { plays(it.word.value) },
        noise = { plays("noise ${it.size}") },
        ends = { ended += it.name },
        saying = saying,
        sounding = sounding,
    )

    private fun plays(name: String): Sound? = Sound(name).takeIf { name !in broken }?.also { started += it }

    private fun clips(vararg words: String) = words.map { Clip(WordId(it), Language.WELSH) }

    private fun noise(nth: Int) = ShortArray(nth)

    private fun over(name: String) = turns.over(started.last { it.name == name })

    private fun names() = started.map(Sound::name)

    @Test
    fun `a word that is being said is not cut off by the next one`() {
        turns.say(clips("dog"), null)
        turns.say(clips("cat"), null)
        assertEquals(listOf("dog"), names())
        assertEquals(emptyList<String>(), ended)
        over("dog")
        assertEquals(listOf("dog", "cat"), names())
    }

    @Test
    fun `of all that is asked for during a word only the last is said after it`() {
        turns.say(clips("dog", "train"), null)
        turns.say(clips("cat"), null)
        turns.say(clips("duck", "egg"), null)
        listOf("dog", "duck", "egg").forEach(::over)
        assertEquals(listOf("dog", "duck", "egg"), names())
        assertFalse(sounding.value)
    }

    @Test
    fun `the noise that answers a touch does not wait for the word, and its own word waits for both`() {
        turns.say(clips("dog"), null)
        turns.say(clips("cat"), noise(1))
        assertEquals(listOf("dog", "noise 1"), names())
        over("dog")
        assertEquals(listOf("dog", "noise 1"), names())
        assertNull(saying.value)
        assertTrue("it is silent under the noise", sounding.value)
        over("noise 1")
        assertEquals("cat", saying.value?.word?.value)
    }

    @Test
    fun `a noise alone takes no word away`() {
        turns.say(clips("dog", "train"), null)
        turns.say(emptyList(), noise(1))
        over("noise 1")
        over("dog")
        assertEquals(listOf("dog", "noise 1", "train"), names())
        assertEquals("train", saying.value?.word?.value)
    }

    @Test
    fun `the next noise takes the place of the one before it`() {
        turns.say(emptyList(), noise(1))
        turns.say(emptyList(), noise(2))
        assertEquals(listOf("noise 1"), ended)
        over("noise 2")
        assertFalse(sounding.value)
    }

    @Test
    fun `a word that cannot be played is passed over, and when nothing can be played it is quiet`() {
        broken += "dog"
        turns.say(clips("dog", "cat"), null)
        assertEquals("cat", saying.value?.word?.value)
        over("cat")
        turns.say(clips("dog"), null)
        assertNull(saying.value)
        assertFalse("somebody would wait for a word that never plays", sounding.value)
    }

    @Test
    fun `stop silences the word, the noise and all that waits`() {
        turns.say(clips("dog"), null)
        turns.say(clips("cat"), noise(1))
        turns.stop()
        assertEquals(listOf("dog", "noise 1"), ended)
        assertNull(saying.value)
        assertFalse(sounding.value)
        over("dog")
        assertEquals("something is said after the stop", listOf("dog", "noise 1"), names())
    }

    @Test
    fun `a squeak is heard only when nothing else sounds`() {
        turns.say(clips("dog"), null)
        turns.squeak(noise(1))
        assertEquals(listOf("dog"), names())
        over("dog")
        turns.squeak(noise(2))
        assertEquals(listOf("dog", "noise 2"), names())
    }
}
