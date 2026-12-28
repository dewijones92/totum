package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressTest {
    private fun clip(id: String, language: Language) = Clip(WordId(id), language)

    private val dog = clip("dog", Language.WELSH)
    private val milk = clip("milk", Language.ENGLISH)
    private val find = Skill.of(Game.FIND, Language.WELSH)
    private val pairs = Skill.of(Game.PAIRS, Language.WELSH)
    private val listen = Skill.of(Game.LISTEN, Language.ENGLISH)

    private val some = Progress()
        .set(find, Step.THIRD)
        .set(pairs, Step.SECOND)
        .set(listen, Step.FOURTH)
        .learnt(Effort(heard = setOf(dog, milk)))

    private fun answers(vararg first: Boolean) = Effort(answers = first.map { Answer(dog, it) })

    @Test
    fun `a word keeps its last five answers`() {
        val word = Progress().learnt(answers(false, false, true, true, false, true, true)).word(dog)
        assertEquals(listOf(true, true, false, true, true), word.firstTries)
        assertTrue(word.heard)
    }

    @Test
    fun `a word is to hear again after two second tries in a row, until it is found at once`() {
        assertFalse("one is not enough", Progress().learnt(answers(false)).word(dog).again)
        val twice = Progress().learnt(answers(true, false, false))
        assertTrue(twice.word(dog).again)
        assertFalse(twice.learnt(answers(true)).word(dog).again)
    }

    @Test
    fun `starting a game again takes its levels in every language and leaves the rest`() {
        val left = some.without(StartAgain.OfGame(Game.FIND))
        assertEquals(Level(), left.level(find))
        assertEquals(some.level(pairs), left.level(pairs))
        assertEquals(some.level(listen), left.level(listen))
        assertEquals(some.words, left.words)
    }

    @Test
    fun `starting a language again takes its levels and words, and leaves pairs and the other languages`() {
        val left = some.without(StartAgain.OfLanguage(Language.WELSH))
        assertEquals(Level(), left.level(find))
        assertEquals(WordSoFar(), left.word(dog))
        assertEquals(some.level(pairs), left.level(pairs))
        assertEquals(some.level(listen), left.level(listen))
        assertEquals(1, left.met(Language.ENGLISH))
    }

    @Test
    fun `starting everything again leaves nothing`() {
        assertEquals(Progress(), some.without(StartAgain.OfEverything))
    }

    @Test
    fun `a game has a pennant for every level climbed in any language, and Pairs has its own five`() {
        val top = Language.entries.fold(Progress()) { so, language ->
            Game.entries.fold(so) { all, game -> all.set(Skill.of(game, language), Step.SIXTH) }
        }
        assertEquals(listOf(0, 0, 0, 0), Game.entries.map(Progress()::pennants))
        assertEquals(mapOf(Game.PAIRS to 5), Game.entries.associateWith(top::pennants).filterValues { it != 15 })
        val lower = top.set(Skill.of(Game.FIND, Language.WELSH), Step.FIRST)
        assertEquals("a pennant was taken down", 15, lower.pennants(Game.FIND))
    }

    @Test
    fun `a level set by hand keeps the highest pennant`() {
        val lower = some.set(find, Step.FIRST).level(find)
        assertEquals(Step.FIRST, lower.step)
        assertEquals(Step.THIRD, lower.pennants)
    }

    @Test
    fun `pairs has one level for all languages`() {
        assertEquals(1, Skill.all(Game.PAIRS).size)
        assertEquals(Language.entries.size, Skill.all(Game.FIND).size)
        assertEquals(Step.SECOND, some.step(Game.PAIRS, Language.MANDARIN))
    }

    @Test
    fun `it is read back as it was kept, each driver alone`() {
        val both = HowItGoes().with(some).with(Progress(), driver = "second")
        assertEquals(both, HowItGoes.decode(HowItGoes.encode(both)))
        assertEquals(some, both.of())
        assertEquals(Progress(), both.of("second"))
    }

    @Test
    fun `what a newer version kept is read as far as it is known`() {
        val newer = """{"drivers":{"first":{"levels":{"find/cy":{"step":"NINTH","pennants":"SECOND","new":1}}}}}"""
        val level = HowItGoes.decode(newer).of().level(find)
        assertEquals(Step.FIRST, level.step)
        assertEquals(Step.SECOND, level.pennants)
    }

    @Test
    fun `eight words of a language can be practised at once`() {
        val clips = Clips.all.filter { it.language == Language.WELSH }.take(9)
        val full = clips.fold(Progress()) { all, clip -> all.practising(clip, true) }
        assertEquals(clips.take(8).map(Clip::key).toSet(), full.practised)
        assertFalse(full.canPractiseMore(Language.WELSH))
        assertTrue(full.canPractiseMore(Language.ENGLISH))
        assertEquals(emptySet<String>(), full.practisingNothing(Language.WELSH).practised)
        assertTrue(full.practising(clips.first(), false).canPractiseMore(Language.WELSH))
        assertEquals("it is a choice, not something learnt", full, full.without(StartAgain.OfEverything))
    }

    @Test
    fun `emptying the practise list of one language leaves the other languages intact`() {
        val mandarin = clip("cat", Language.MANDARIN)
        val practised = Progress()
            .practising(dog, true)
            .practising(milk, true)
            .practising(mandarin, true)
        val cleared = practised.practisingNothing(Language.WELSH)
        assertFalse(cleared.practises(dog))
        assertTrue(cleared.practises(milk))
        assertTrue(cleared.practises(mandarin))
    }
}
