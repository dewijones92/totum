package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class StreakAndRewardsTest {
    private val dog = picture("dog")
    private val train = picture("train")
    private val egg = picture("egg")
    private val welsh = KidsSettings(languages = setOf(Language.WELSH))

    @Test
    fun `first-try finds build a glowing streak and a miss breaks it gently`() {
        var round: Round = FindRound(
            Language.WELSH,
            List(4) { Question(dog, listOf(train, egg), place = 0) },
            offered = 3,
        )
        var streak = RoundStreak()
        repeat(3) {
            val next = round.tap(0).round
            streak = streak.after(round, 0, next)
            round = next
        }
        assertEquals(3, streak.current)
        assertEquals(3, streak.best)
        assertTrue(streak.glowing)
        assertFalse(streak.broken)

        val missed = round.tap(1).round
        streak = streak.after(round, 1, missed)
        assertEquals(0, streak.current)
        assertEquals(3, streak.best)
        assertTrue(streak.broken)
        assertFalse(streak.glowing)

        val recovered = missed.tap(0).round
        streak = streak.after(missed, 0, recovered)
        assertEquals("finding after a miss does not count as a first-try streak", 0, streak.current)
    }

    @Test
    fun `counting and pairs streaks grow on clean taps and break on mistakes`() {
        var count: Round = CountRound(Language.WELSH, "🦆", Words.numbers.take(4))
        var countStreak = RoundStreak()
        listOf(0, 1, 1, 2).forEach { spot ->
            val next = count.tap(spot).round
            countStreak = countStreak.after(count, spot, next)
            count = next
        }
        assertEquals(1, countStreak.current)
        assertEquals(2, countStreak.best)
        assertFalse(countStreak.broken)

        var pairs: Round = PairsRound(Language.WELSH, listOf(dog, train, dog, train))
        var pairsStreak = RoundStreak()
        listOf(0, 1, 2, 0).forEach { spot ->
            val next = pairs.tap(spot).round
            pairsStreak = pairsStreak.after(pairs, spot, next)
            pairs = next
        }
        assertEquals(1, pairsStreak.current)
        assertEquals(1, pairsStreak.best)
    }

    @Test
    fun `clean graded rounds unlock all four visual rewards and a miss resets the round streak`() {
        var progress = Progress()
        val rounds = Rounds(welsh, Random(1), progress = { progress })

        fun playCleanFind() {
            var round = rounds.next(Game.FIND) as FindRound
            var effort = Effort()
            while (!round.finished) {
                val spot = round.targetSpot
                val next = round.tap(spot).round as FindRound
                effort = effort.after(round, spot, next)
                round = next
            }
            progress = progress.played(round, effort, day = 1)
        }

        fun playMissedFind() {
            var round = rounds.next(Game.FIND) as FindRound
            var effort = Effort()
            val wrong = (round.targetSpot + 1) % round.choices.size
            val missed = round.tap(wrong).round as FindRound
            effort = effort.after(round, wrong, missed)
            round = missed
            while (!round.finished) {
                val spot = round.targetSpot
                val next = round.tap(spot).round as FindRound
                effort = effort.after(round, spot, next)
                round = next
            }
            progress = progress.played(round, effort, day = 1)
        }

        playCleanFind()
        assertEquals(1, progress.cleanRounds)
        assertEquals(emptySet<Reward>(), progress.rewards)

        playCleanFind()
        assertEquals(2, progress.cleanRounds)
        assertTrue(Reward.STAR_TRAIL in progress.rewards)

        playMissedFind()
        assertEquals("a round with a miss resets the clean-round streak", 0, progress.cleanRounds)
        assertTrue("unlocked rewards stay earned", Reward.STAR_TRAIL in progress.rewards)

        repeat(8) { playCleanFind() }
        assertEquals(Reward.entries.toSet(), progress.rewards)
    }

    @Test
    fun `random tapping in find does not earn vehicle rewards`() {
        val rewarded = (1..40).count { seed ->
            var progress = Progress()
            val random = Random(seed)
            val rounds = Rounds(welsh, random, progress = { progress })
            repeat(30) {
                var round = rounds.next(Game.FIND) as FindRound
                var effort = Effort()
                while (!round.finished) {
                    val spot = random.nextInt(round.choices.size)
                    val next = round.tap(spot).round as FindRound
                    effort = effort.after(round, spot, next)
                    round = next
                }
                progress = progress.played(round, effort, day = 1)
            }
            progress.rewards.isNotEmpty()
        }
        assertEquals("random tapping unlocked rewards in $rewarded of 40 runs", 0, rewarded)
    }

    @Test
    fun `listening alone never unlocks graded rewards and rewards survive json round trip`() {
        var progress = Progress()
        val rounds = Rounds(welsh, Random(2), progress = { progress })
        repeat(10) {
            var round = rounds.next(Game.LISTEN) as ListenRound
            var effort = Effort()
            round.pictures.indices.forEach { spot ->
                val next = round.tap(spot).round as ListenRound
                effort = effort.after(round, spot, next)
                round = next
            }
            progress = progress.played(round, effort, day = 1)
        }
        assertEquals(emptySet<Reward>(), progress.rewards)

        val saved = Progress(cleanRounds = 4, rewards = setOf(Reward.STAR_TRAIL, Reward.FESTIVE_BUNTING))
        val encoded = HowItGoes.encode(HowItGoes().with(saved))
        assertEquals(saved, HowItGoes.decode(encoded).of())
        assertEquals(Progress(), saved.without(StartAgain.OfEverything))
    }

    private fun picture(id: String) = Words[WordId(id)].let { Picture(it, it.pictures.first()) }
}
