package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Test

class FriendTest {
    private fun picture(id: String) = Words[WordId(id)].let { Picture(it, it.pictures.first()) }

    private fun friend(id: String, language: Language = Language.WELSH) =
        Friend(picture(id).drawn, Clip(WordId(id), language))

    @Test
    fun `whoever was touched gets off, and says its word in the language of the round`() {
        val round = ListenRound(Language.WELSH, listOf("dog", "train", "cat").map(::picture), heard = listOf(2, 0))
        assertEquals(listOf(friend("cat"), friend("dog")), round.friends())
    }

    @Test
    fun `the ones that were found and the pairs get off`() {
        val questions = listOf("train", "egg").map { Question(picture(it), listOf(picture("dog")), place = 0) }
        assertEquals(
            listOf(friend("train", Language.MANDARIN), friend("egg", Language.MANDARIN)),
            FindRound(Language.MANDARIN, questions, found = 2).friends(),
        )
        val bears = listOf("bear", "bear").map(::picture)
        val pairs = PairsRound(Language.ENGLISH, bears, matched = listOf(WordId("bear")))
        assertEquals(listOf(friend("bear", Language.ENGLISH)), pairs.friends())
    }

    @Test
    fun `everybody that was counted gets off, and each says its own number`() = Rounds.COUNTED.forEach { thing ->
        val round = CountRound(Language.MANDARIN, thing, Words.numbers.take(4), counted = listOf(2, 0, 3, 1))
        val each = listOf("one", "two", "three", "four").map { Friend(thing, Clip(WordId(it), Language.MANDARIN)) }
        assertEquals(each, round.friends())
        assertEquals("one took the place of another", each, emptyList<Friend>().joinedBy(each))
    }

    @Test
    fun `a new flock of ducks takes the place of the one before`() {
        fun ducks(many: Int, language: Language) =
            Words.numbers.take(many).map { Friend("🦆", Clip(it.id, language)) }
        val before = ducks(many = 3, Language.WELSH) + friend("dog")
        assertEquals(ducks(many = 4, Language.ENGLISH) + friend("dog"), before.joinedBy(ducks(4, Language.ENGLISH)))
        assertEquals("six is the most", MOST_FRIENDS, before.joinedBy(ducks(many = 10, Language.ENGLISH)).size)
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
