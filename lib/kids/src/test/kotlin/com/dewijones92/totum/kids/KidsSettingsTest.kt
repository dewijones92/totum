package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KidsSettingsTest {
    private val dog = Clip(WordId("dog"), Language.WELSH)

    @Test
    fun `everything is on at first`() {
        val settings = KidsSettings()
        assertEquals(Language.entries.toSet(), settings.languages)
        assertEquals(Game.entries.toSet(), settings.games)
        assertFalse(settings.leavesOut(dog))
    }

    @Test
    fun `a word is left out in one language and can be put back`() {
        val out = KidsSettings().leavingOut(dog, out = true)
        assertTrue(out.leavesOut(dog))
        assertFalse(out.words(Language.WELSH).any { it.id == dog.word })
        assertTrue(out.words(Language.ENGLISH).any { it.id == dog.word })
        assertEquals(KidsSettings(), out.leavingOut(dog, out = false))
    }

    @Test
    fun `it is kept and read back the same`() {
        val settings = KidsSettings().with(Language.ENGLISH, on = false).with(Game.PAIRS, on = false)
            .leavingOut(dog, out = true)
        assertEquals(settings, KidsSettings.decode(KidsSettings.encode(settings)))
        assertEquals(KidsSettings(), KidsSettings.decode("""{"from a later version":1}"""))
    }

    @Test
    fun `a recording gives a sound to a word that has none, and to one that was left out`() {
        val ear = Clip(WordId("ear"), Language.ENGLISH)
        val out = KidsSettings().leavingOut(dog, out = true)
        assertFalse(ear.word in out.words(Language.ENGLISH).map(Word::id))
        assertTrue(ear.word in out.words(Language.ENGLISH, recorded = setOf(ear)).map(Word::id))
        assertTrue(dog.word in out.words(Language.WELSH, recorded = setOf(dog)).map(Word::id))
        assertFalse(dog.word in out.words(Language.WELSH, recorded = setOf(ear)).map(Word::id))
    }
}
