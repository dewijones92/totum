package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class FriendTest {
    private val rounds = Rounds(KidsSettings(), Random(1))

    private fun picture(id: String) = Words[WordId(id)].let { Picture(it, it.pictures.first()) }

    private fun friend(id: String, language: Language = Language.WELSH) =
        Friend(picture(id).drawn, Clip(WordId(id), language))

    @Test
    fun `whoever was touched gets off, and says its word in the language of the round`() {
        val round = ListenRound(Language.WELSH, listOf("dog", "train", "cat").map(::picture), heard = listOf(2, 0))
        assertEquals(listOf(friend("cat"), friend("dog")), rounds.friends(round))
    }

    @Test
    fun `the ones that were found and the pairs get off`() {
        val questions = listOf("train", "egg").map { Question(picture(it), listOf(picture("dog")), place = 0) }
        assertEquals(
            listOf(friend("train", Language.MANDARIN), friend("egg", Language.MANDARIN)),
            rounds.friends(FindRound(Language.MANDARIN, questions, found = 2)),
        )
        val bears = listOf("bear", "bear").map(::picture)
        val pairs = PairsRound(Language.ENGLISH, bears, matched = listOf(WordId("bear")))
        assertEquals(listOf(friend("bear", Language.ENGLISH)), rounds.friends(pairs))
    }

    @Test
    fun `of many counted alike one gets off, and nobody where the picture has no word of its own`() {
        fun counted(thing: String) = CountRound(Language.WELSH, thing, Words.numbers.take(3), counted = listOf(0, 1, 2))
        assertEquals(listOf(friend("duck")), rounds.friends(counted("🦆")))
        assertEquals(listOf(Friend("🦕", Clip(WordId("dinosaur"), Language.WELSH))), rounds.friends(counted("🦕")))
        assertEquals(emptyList<Friend>(), rounds.friends(counted("🚃")))
    }

    @Test
    fun `a counted animal whose word is left out stays aboard`() {
        val quiet = Rounds(KidsSettings().leavingOut(Clip(WordId("duck"), Language.WELSH), out = true), Random(1))
        val ducks = CountRound(Language.WELSH, "🦆", Words.numbers.take(3), counted = listOf(0, 1, 2))
        assertEquals(emptyList<Friend>(), quiet.friends(ducks))
    }

    @Test
    fun `the meadow holds six at most, the newest first, and nobody twice`() {
        val first = listOf("dog", "cat", "cow", "pig").map(::friend)
        val then = listOf(friend("cat", Language.ENGLISH), friend("bear"), friend("lion"))
        val meadow = first.joinedBy(then)
        assertEquals(then + listOf("dog", "cow", "pig").map(::friend), meadow)
        assertEquals(MOST_FRIENDS, meadow.joinedBy(listOf("bus", "car").map(::friend)).size)
        assertEquals(MOST_FRIENDS, first.joinedBy(listOf("bus", "car", "bike").map(::friend), room = 99).size)
        assertEquals(then, first.joinedBy(then, room = 3))
    }
}
