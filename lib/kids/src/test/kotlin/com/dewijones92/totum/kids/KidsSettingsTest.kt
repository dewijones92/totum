package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KidsSettingsTest {
    private val dog = Clip(WordId("dog"), Language.WELSH)

    @Test
    fun `a family's own words for grandma and grandad are written and said, in that language only`() {
        val grandma = WordId("grandma")
        fun of(settings: KidsSettings) = settings.words.first { it.id == grandma }
        val usual = KidsSettings()
        val chosen = usual.with(Language.MANDARIN, "waipo").with(Language.WELSH, "nain")
        assertEquals(listOf("奶奶", "mam-gu", "grandma"), Language.entries.map(of(usual)::writtenIn))
        assertEquals(listOf("外婆", "nain", "grandma"), Language.entries.map(of(chosen)::writtenIn))
        assertEquals("wàipó", Reading.PINYIN.of(of(chosen).clip(Language.MANDARIN)))
        assertEquals(usual, chosen.with(Language.MANDARIN, null).with(Language.WELSH, null))
    }

    @Test
    fun `a word that has no sound yet is not in a game until somebody records it`() {
        val instead = Words.instead.first { it.pair == "ama" }
        val settings = KidsSettings().with(Language.MANDARIN, "ama").leavingOut(instead.clip, true)
        fun there(recorded: Set<Clip>) = settings.words(Language.MANDARIN, recorded).any { it.id == instead.of }
        assertFalse(there(emptySet()))
        assertTrue(there(setOf(instead.clip)))
    }

    @Test
    fun `each pair has both a grandma and a grandad`() {
        Words.instead.groupBy { it.clip.language to it.pair }.values.forEach { pair ->
            assertEquals(setOf(WordId("grandma"), WordId("grandad")), pair.map(Instead::of).toSet())
        }
    }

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
            .leavingOut(dog, out = true).copy(written = false, reading = Reading.ZHUYIN).with(Language.WELSH, "nain")
        assertEquals(settings, KidsSettings.decode(KidsSettings.encode(settings)))
        assertEquals(KidsSettings(), KidsSettings.decode("""{"from a later version":1}"""))
    }

    @Test
    fun `settings kept before there were more games keep what was off, and leave a new game on`() {
        val before = """{"games":["LISTEN","COUNT"],"leftOut":["cy/dog"]}"""
        val read = KidsSettings.decode(before)
        assertEquals(setOf(Game.FIND, Game.PAIRS), read.gamesOff)
        assertTrue(read.leavesOut(dog))
        assertEquals(read, KidsSettings.decode(KidsSettings.encode(read)))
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
