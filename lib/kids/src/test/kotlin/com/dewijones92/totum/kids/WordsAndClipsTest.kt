package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WordsAndClipsTest {
    @Test
    fun `every word is there once, with a picture and every language`() {
        assertEquals(Words.all.map(Word::id).distinct(), Words.all.map(Word::id))
        Words.all.forEach { word ->
            assertTrue("${word.id}", word.pictures.all(String::isNotBlank) && word.pinyin.isNotBlank())
            assertTrue("${word.id}", word.looksLike.isNotBlank())
            Language.entries.forEach { assertTrue("${word.id} $it", word.written.getValue(it).isNotBlank()) }
        }
    }

    @Test
    fun `the Mandarin words are in traditional characters`() {
        val simplified = "猫马猪鸡鸭鱼鸟狮鲸龙车机飞护红蓝黄绿苹面饼饭妈爷脚齿头宝"
        Words.clips.filter { it.language == Language.MANDARIN }.map(Words::written)
            .forEach { word -> assertEquals(word, "", word.filter { it in simplified }) }
    }

    @Test
    fun `a word that was there before is another one than now`() {
        Words.before.forEach { (clip, word) -> assertNotEquals(Words[clip.word].written.getValue(clip.language), word) }
    }

    @Test
    fun `the usual voice of a language is the one most of its words have`() {
        assertEquals("Yue Tan", Clips.usualVoice.getValue(Language.MANDARIN))
        assertEquals(Language.entries.toSet(), Clips.usualVoice.keys)
    }

    @Test
    fun `the numbers are one to ten, in order`() {
        assertEquals((1..10).map(Int::toString), Words.numbers.map { it.pictures.single() })
    }

    @Test
    fun `every sound is of a word there is, and every credit is used`() {
        assertEquals(emptySet<Clip>(), Clips.all - Words.clips.toSet())
        val credits = Clips.credits.map(Credit::key)
        assertEquals(credits.distinct(), credits)
        assertEquals(credits.toSet(), Clips.creditOf.values.toSet())
    }

    @Test
    fun `one word has no sound, and all others have one`() {
        val silent = setOf(Clip(WordId("grandma-ama"), Language.MANDARIN))
        assertEquals(silent, Words.clips.toSet() - Clips.all)
    }

    @Test
    fun `a clip the computers were not sure of is one the app has`() {
        assertEquals(emptySet<Clip>(), Clips.notSure - Clips.all)
        assertTrue(Clip(WordId("ear"), Language.ENGLISH) in Clips.notSure)
    }

    @Test
    fun `every credit names its author, its licence, its link and what was changed`() {
        (Clips.credits + Calls.credits).forEach { credit ->
            listOf(credit.author, credit.work, credit.licence, credit.changes).forEach {
                assertTrue(credit.key, it.isNotBlank())
            }
            assertTrue(credit.key, credit.link.startsWith("https://"))
            assertTrue(credit.key, credit.licenceLink.startsWith("https://"))
        }
    }

    @Test
    fun `only licences that let a free app carry the sound`() {
        val allowed = listOf("CC0", "CC BY ", "CC BY-SA ", "Apache-2.0", "MIT", "Public domain")
        (Clips.credits + Calls.credits).forEach { credit ->
            assertTrue("${credit.key}: ${credit.licence}", allowed.any(credit.licence::startsWith))
        }
    }

    @Test
    fun `every call is of an animal, and none stands there twice`() {
        val animals = Words.all.filter { it.set == WordSet.ANIMALS }.map(Word::id)
        assertEquals(emptyList<Call>(), Calls.all.filterNot { it.animal in animals })
        assertEquals(Calls.credits.size, Calls.all.size)
        assertEquals(null, Calls.of(WordId("dragon")))
    }

    @Test
    fun `each language can say enough for every game`() {
        Language.entries.forEach { language ->
            assertEquals("$language", Game.entries, Rounds(KidsSettings(languages = setOf(language))).games)
        }
    }
}
