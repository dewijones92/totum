package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.SilentKidsVoice
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.kids.WordId
import org.junit.Assert.assertEquals
import org.junit.Test

class TravelsTest {
    private val voice = SilentKidsVoice()
    private val two = Clip(WordId("two"), Language.ENGLISH)
    private val cow = Clip(WordId("cow"), Language.ENGLISH)
    private val settings = KidsSettings(languages = setOf(Language.ENGLISH))
        .leavingOut(two, out = true)
        .leavingOut(cow, out = true)

    private fun travels(recorded: Set<Clip> = emptySet()) = Travels(Voyage(), settings, voice, recorded) {}

    private fun heard() = voice.said.flatten()

    @Test
    fun `a word that was switched off is not said on the journey either, but it is still written`() {
        val travels = travels()
        travels.say("cow")
        travels.turn(Language.ENGLISH)
        travels.voice.say(listOf(cow))
        assertEquals(emptyList<Clip>(), heard())
        assertEquals(cow, travels.clip("cow"))
        travels.say(listOf("cow", "hen"))
        assertEquals(listOf(Clip(WordId("hen"), Language.ENGLISH)), heard())
    }

    @Test
    fun `a sound of Mango's is heard also when its word was switched off`() {
        travels().voice.say(listOf(cow), after = shortArrayOf(1))
        assertEquals(1, voice.before.size)
        assertEquals(emptyList<Clip>(), heard())
    }

    @Test
    fun `counting leaves out the number that was switched off`() {
        val travels = travels()
        (1..3).forEach(travels::count)
        assertEquals(listOf("one", "three").map { Clip(WordId(it), Language.ENGLISH) }, heard())
    }

    @Test
    fun `a word that was switched off is said when the family recorded it`() {
        val travels = travels(recorded = setOf(two, cow))
        travels.say("cow")
        travels.count(2)
        assertEquals(listOf(cow, two), heard())
    }
}
