package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.CountRound
import com.dewijones92.totum.kids.Effort
import com.dewijones92.totum.kids.FindRound
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.ListenRound
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.PairsRound
import com.dewijones92.totum.kids.Pick
import com.dewijones92.totum.kids.Picture
import com.dewijones92.totum.kids.Progress
import com.dewijones92.totum.kids.Question
import com.dewijones92.totum.kids.Reward
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.Rounds
import com.dewijones92.totum.kids.SilentKidsVoice
import com.dewijones92.totum.kids.Skill
import com.dewijones92.totum.kids.Step
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.kids.mango.Heart
import com.dewijones92.totum.kids.mango.Mood
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class VisitTest {
    private val voice = SilentKidsVoice()
    private val visit = Visit(Rounds(KidsSettings(), Random(1)), voice)

    private fun hello(language: Language) = Clip(Words.greeting.id, language)

    @Test
    fun `a flag says hello, and every round after it is in that language`() {
        visit.choose(Language.WELSH)
        assertEquals(listOf(hello(Language.WELSH)), voice.said.last())
        Game.entries.forEach { game ->
            visit.play(game)
            assertEquals(Language.WELSH, visit.round!!.language)
            visit.leave()
        }
    }

    @Test
    fun `the rainbow says hello in every language, and they take turns again`() {
        visit.choose(Language.WELSH)
        visit.choose(null)
        assertEquals(Language.entries.map(::hello), voice.said.last())
        val heard = List(3) {
            visit.play(Game.LISTEN)
            visit.round!!.language
        }
        assertEquals(Language.entries.toSet(), heard.toSet())
    }

    @Test
    fun `another language keeps the pictures and what is aboard, and says the last word again`() {
        visit.choose(Language.WELSH)
        visit.play(Game.LISTEN)
        visit.tap(2)
        val before = visit.round as ListenRound
        visit.turn()
        val after = visit.round as ListenRound
        assertEquals(Language.ENGLISH, after.language)
        assertEquals(before.pictures, after.pictures)
        assertEquals(before.aboard, after.aboard)
        assertEquals(listOf(Clip(before.pictures[2].word.id, Language.ENGLISH)), voice.said.last())
        assertEquals("the choice goes with it", Language.ENGLISH, visit.chosen)
    }

    @Test
    fun `where is asks its question again in the other language`() {
        visit.play(Game.FIND)
        val asked = (visit.round as FindRound).question!!
        visit.turn()
        val language = visit.round!!.language
        assertEquals(listOf(asked.copy(language = language)), voice.said.last())
        assertNull("the rainbow stays the choice", visit.chosen)
    }

    @Test
    fun `before anything was said, another language says hello`() {
        visit.choose(Language.ENGLISH)
        visit.play(Game.PAIRS)
        visit.turn()
        assertEquals(listOf(hello(Language.MANDARIN)), voice.said.last())
    }

    @Test
    fun `a family's own word goes on as the word of the other language, and comes back as its own`() {
        val settings = KidsSettings().with(Language.MANDARIN, "waipo").with(Language.WELSH, "nain")
        val grandma = settings.words.first { it.id == WordId("grandma") }
        val round = ListenRound(Language.MANDARIN, listOf(Picture(grandma, grandma.pictures.first())))
        val family = Visit(Rounds(settings, Random(1)), voice, round)
        family.tap(0)
        assertEquals(listOf(Clip(WordId("grandma-waipo"), Language.MANDARIN)), voice.said.last())
        listOf(Language.WELSH, Language.ENGLISH, Language.MANDARIN).forEach { language ->
            family.turn()
            assertEquals(listOf(grandma.clip(language)), voice.said.last())
        }
        assertEquals(WordId("grandma-waipo"), voice.said.last().single().word)
    }

    @Test
    fun `a hello that was left out is not said, what was being said stops, and the language changes`() {
        val settings = KidsSettings().leavingOut(hello(Language.WELSH), true)
        val visit = Visit(Rounds(settings, Random(1)), voice)
        visit.choose(null)
        assertEquals(listOf(hello(Language.MANDARIN), hello(Language.ENGLISH)), voice.said.last())
        val before = voice.said.size
        visit.choose(Language.WELSH)
        assertEquals(before to 1, voice.said.size to voice.stops)
        assertEquals(Language.WELSH, visit.chosen)
        visit.choose(Language.MANDARIN)
        visit.play(Game.PAIRS)
        val dealt = voice.said.size
        visit.turn()
        assertEquals(Language.WELSH, visit.round!!.language)
        assertEquals(dealt to 2, voice.said.size to voice.stops)
    }

    @Test
    fun `the first wrong pick already makes Mango curious, and a word heard again does not`() {
        fun picture(id: String) = Words[WordId(id)].let { Picture(it, it.pictures.first()) }
        val (dog, train) = listOf("dog", "train").map(::picture)
        fun moodsOf(round: Round, vararg spots: Int): List<Mood> {
            var heart = Heart()
            val game = Visit(Rounds(KidsSettings(), Random(1)), voice, round)
            game.tells = { heart = Heart().feels(it, 1_000) }
            return spots.map { spot ->
                game.tap(spot)
                heart.mood(1_000)
            }
        }
        val find = FindRound(Language.WELSH, listOf(Question(dog, listOf(train), place = 0)))
        assertEquals(listOf(Mood.Curious, Mood.Curious, Mood.Cheers), moodsOf(find, 1, 1, 0))
        val pairs = PairsRound(Language.WELSH, listOf(dog, train, dog, train))
        assertEquals(listOf(Mood.Rests, Mood.Curious, Mood.Rests, Mood.Cheers), moodsOf(pairs, 0, 1, 2, 0))
        assertEquals(listOf(Mood.Cheers, Mood.Rests), moodsOf(ListenRound(Language.WELSH, listOf(dog, train)), 0, 0))
    }

    @Test
    fun `with one language on there is nothing to turn to`() {
        val alone = Visit(Rounds(KidsSettings(languages = setOf(Language.WELSH)), Random(1)), voice)
        assertEquals(listOf(Language.WELSH), alone.languages)
        alone.play(Game.LISTEN)
        val round = alone.round
        alone.turn()
        assertEquals(round, alone.round)
        assertEquals(emptyList<List<Clip>>(), voice.said.filter(List<Clip>::isNotEmpty))
    }

    @Test
    fun `a finished round is told once, with the words that were heard`() {
        val told = mutableListOf<Pair<Round, Effort>>()
        val visit = Visit(Rounds(KidsSettings(), Random(1)), voice) { round, effort -> told.add(round to effort) }
        val felt = mutableListOf<Happening>()
        visit.tells = { felt += it }
        visit.choose(Language.WELSH)
        visit.play(Game.LISTEN)
        repeat(5) { visit.tap(it) }
        assertEquals(emptyList<Pair<Round, Effort>>(), told)
        repeat(2) { visit.tap(5) }
        val (round, effort) = told.single()
        assertEquals(round.words.map { it.clip(Language.WELSH) }.toSet(), effort.heard)
        assertEquals("that was a new pennant", Game.LISTEN, visit.pennant)
        assertEquals("Mango slides for it once", 1, felt.count { it == Happening.StopDone })
        visit.play(Game.FIND)
        assertNull("it is new for one look only", visit.pennant)
    }

    @Test
    fun `on a low screen there are never more than four pairs`() {
        listOf(Step.FOURTH to 5, Step.FIFTH to 6, Step.SIXTH to 6).forEach { (step, full) ->
            val top = Progress().set(Skill.of(Game.PAIRS, Language.WELSH), step)
            val visit = Visit(Rounds(KidsSettings(), Random(1), progress = { top }), voice)
            listOf(true to 4, false to full).forEach { (low, pairs) ->
                visit.fits(low)
                visit.play(Game.PAIRS)
                assertEquals("$step low=$low", pairs, visit.round!!.wagons)
            }
        }
    }

    @Test
    fun `right and wrong taps play chime and nudge cues, track marks and update streak`() {
        fun picture(id: String) = Words[WordId(id)].let { Picture(it, it.pictures.first()) }
        val (dog, train, egg) = listOf("dog", "train", "egg").map(::picture)
        val round = FindRound(
            Language.WELSH,
            listOf(Question(dog, listOf(train, egg), place = 0), Question(egg, listOf(dog, train), place = 0)),
            offered = 3,
        )
        val game = Visit(Rounds(KidsSettings(), Random(1)), voice, round)
        game.tap(1)
        assertEquals(Noise.NUDGE.sound, voice.before.last())
        assertEquals(Pick.SOMETHING_ELSE, game.feedback!!.pick)
        assertEquals(CardMark.TRY_AGAIN, markOf(round, 1, game.feedback))
        assertEquals(CardMark.NONE, markOf(round, 0, game.feedback))
        assertEquals(0, game.streak.current)

        game.tap(2)
        assertEquals(CardMark.DIMMED, markOf(round, 1, game.feedback))
        assertEquals(CardMark.TRY_AGAIN, markOf(round, 2, game.feedback))
        assertTrue((game.round as FindRound).hintReady)

        game.tap(0)
        assertEquals(Noise.CHIME.sound, voice.before.last())
        assertEquals(CardMark.RIGHT, markOf(round, 0, game.feedback))
        assertEquals(CardMark.NONE, markOf(game.round!!, 0, game.feedback))

        game.tap(0)
        assertEquals(1, game.streak.current)
        assertFalse(game.streak.broken)
    }

    @Test
    fun `pairs and count marks reflect matched, mismatched and counted cards`() {
        fun picture(id: String) = Words[WordId(id)].let { Picture(it, it.pictures.first()) }
        val (dog, train) = listOf("dog", "train").map(::picture)
        val pairs = PairsRound(Language.WELSH, listOf(dog, train, dog, train))
        val mismatched = pairs.tap(0).round.tap(1).round
        assertEquals(CardMark.TRY_AGAIN, markOf(mismatched, 0, null))
        assertEquals(CardMark.TRY_AGAIN, markOf(mismatched, 1, null))
        val matched = mismatched.tap(2).round.tap(0).round
        assertEquals(CardMark.RIGHT, markOf(matched, 0, null))
        assertEquals(CardMark.RIGHT, markOf(matched, 2, null))

        val count = CountRound(Language.WELSH, "🦆", Words.numbers.take(4)).tap(2).round
        assertEquals(CardMark.RIGHT, markOf(count, 2, null))
        assertEquals(CardMark.NONE, markOf(count, 0, null))
    }

    @Test
    fun `unlocked rewards refresh on the visit after a finished round`() {
        var progress = Progress(cleanRounds = 1).set(Skill.of(Game.FIND, Language.WELSH), Step.SECOND)
        val round = CountRound(Language.WELSH, "🦆", Words.numbers.take(3))
        val game = Visit(Rounds(KidsSettings(), Random(1), progress = { progress }), voice, round) { _, _ ->
            progress = progress.copy(rewards = setOf(Reward.STAR_TRAIL))
            false
        }
        assertEquals(emptySet<Reward>(), game.rewards)
        repeat(3) { game.tap(it) }
        assertEquals(setOf(Reward.STAR_TRAIL), game.rewards)
    }
}
