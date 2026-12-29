package com.dewijones92.totum.kids

import com.dewijones92.totum.kids.mango.Treasure
import com.dewijones92.totum.kids.mango.Wardrobe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class VoyageTest {
    private val cow = Passenger.Ours("🐮", WordId("cow"))
    private val cake = Cake(layers = 2).begin(WordId("blue"), Dot(0.2f, 0.2f)).draw(Dot(0.4f, 0.3f)).copy(candles = 3)
    private val packed = Luggage(listOf(cow), cake)

    private val birthday = Chapter.BIRTHDAY.stops.toTypedArray()
    private val story = Stop.entries.toTypedArray()

    private fun after(vararg stops: Stop) = stops.fold(Voyage()) { voyage, stop -> voyage.finished(stop, packed) }

    @Test
    fun `the train goes on by one stop, and what was made goes along`() {
        val voyage = after(Stop.PATCH, Stop.BAKERY)
        assertEquals(Stop.FLIGHT, voyage.train)
        assertEquals(packed, voyage.luggage)
        assertEquals(setOf(Stop.PATCH, Stop.BAKERY), voyage.stickers)
    }

    @Test
    fun `after the party the train goes on empty to the next chapter, and every place behind it stays open`() {
        val voyage = after(*birthday)
        assertEquals(0, voyage.ride)
        assertEquals(Stop.DIG, voyage.train)
        assertEquals(Luggage(), voyage.luggage)
        assertEquals("the cake of the last party can be looked at", cake, voyage.lastCake)
        assertTrue(birthday.all(voyage::open))
        assertTrue(voyage.reached(Chapter.VALLEY))
        assertFalse(voyage.reached(Chapter.HARBOUR))
    }

    @Test
    fun `after the last place a new round begins at the first, and every place stays open`() {
        val voyage = after(*story)
        assertEquals(1, voyage.ride)
        assertEquals(Stop.entries.first(), voyage.train)
        assertTrue(Stop.entries.all(voyage::open))
        assertTrue(Chapter.entries.all { voyage.coloured(it) == 1f })
        assertEquals("another number of candles", true, voyage.candles != Voyage().candles)
    }

    @Test
    fun `whoever had the birthday before there was more goes on to the next chapter, unless a grown-up chose`() {
        val played = """"ride":2,"stickers":["PATCH","BAKERY","FLIGHT","PARTY"]"""
        val old = Voyage.decode("""{"train":"PATCH",$played}""")
        assertEquals(Stop.DIG, old.train)
        assertEquals("the animals of both rides were met", 2, old.patchesPlayed)
        val inTheMiddle = Voyage.decode("""{"train":"BAKERY",$played}""")
        assertEquals("a birthday that has begun is finished first", Stop.BAKERY, inTheMiddle.train)
        assertEquals("the animals of all three rides were met", 3, inTheMiddle.patchesPlayed)
        listOf(old, inTheMiddle).forEach { voyage ->
            assertEquals("a birthday is not a round through all worlds", 0, voyage.ride)
            assertEquals("gold stars before the first round is over", List(Voyage.COLOURS) { 0f }, voyage.starred)
            assertEquals(birthday.toSet(), voyage.stickers)
        }
        val byHand = Voyage.decode(Voyage.encode(old.openedAt(Stop.PATCH)))
        assertEquals(Stop.PATCH, byHand.train)
        assertEquals(Stop.BAKERY, byHand.finished(Stop.PATCH, packed).train)
    }

    @Test
    fun `an older journey keeps all it has, and only the number of rounds begins anew`() {
        val box = """"wardrobe":{"box":["DRIVERS_CAP","STRAW_HAT"],"worn":["STRAW_HAT"]}"""
        val had = """{"ride":3,"train":"FLIGHT","patches":7,"stickers":["PATCH","BAKERY","FLIGHT","PARTY"],$box}"""
        val voyage = Voyage.decode(had)
        val straw = Treasure.STRAW_HAT
        assertEquals(Wardrobe(setOf(Treasure.DRIVERS_CAP, straw), setOf(straw)), voyage.wardrobe)
        assertEquals(7, voyage.patchesPlayed)
        assertEquals(birthday.toSet(), voyage.stickers)
        assertEquals(Stop.FLIGHT, voyage.train)
        assertEquals("opened again nothing changes", voyage, Voyage.decode(Voyage.encode(voyage)))
    }

    @Test
    fun `a round that was really made stays one, also when a grown-up left out worlds on the way`() {
        val whole = after(*story)
        assertEquals(whole, Voyage.decode(Voyage.encode(whole)))
        val shorter = after(*birthday).openedAt(Stop.FIREWORKS).finished(Stop.FIREWORKS, packed)
        assertEquals(1, shorter.ride)
        assertEquals("the gold stars are taken away again", 1, Voyage.decode(Voyage.encode(shorter)).ride)
    }

    @Test
    fun `each time the patch is played other animals wait there`() {
        val again = after(Stop.PATCH).finished(Stop.PATCH, packed)
        assertEquals(2, again.patchesPlayed)
        assertEquals("the train stays", Stop.BAKERY, again.train)
        assertEquals(PumpkinField.of(2).finds, PumpkinField.of(again.patchesPlayed).finds)
    }

    @Test
    fun `a stop that was reached is open, and one further on is not there yet`() {
        val voyage = after(Stop.PATCH)
        assertTrue(voyage.open(Stop.PATCH) && voyage.open(Stop.BAKERY))
        assertFalse(voyage.open(Stop.PARTY))
    }

    @Test
    fun `playing an earlier stop again leaves the train, and its new cake travels`() {
        val other = packed.copy(cake = Cake(layers = 1))
        val voyage = after(Stop.PATCH, Stop.BAKERY).finished(Stop.BAKERY, other)
        assertEquals(Stop.FLIGHT, voyage.train)
        assertEquals(other, voyage.luggage)
    }

    @Test
    fun `a child who leaves in the middle finds the train and the half painted cake again`() {
        val half = Luggage(listOf(cow), cake.copy(candles = 0))
        val voyage = Voyage.decode(Voyage.encode(after(Stop.PATCH).keeping(Stop.BAKERY, half)))
        assertEquals(Stop.BAKERY, voyage.train)
        assertEquals(half, voyage.luggage)
        assertFalse(Stop.BAKERY in voyage.stickers)
    }

    @Test
    fun `no birthday has as many candles as the one before, and every number from one to five comes`() {
        val random = Random(7)
        val last = Stop.entries.last()
        val birthdays = generateSequence(Voyage(train = last)) {
            it.finished(last, packed, random).copy(train = last)
        }.map(Voyage::candles).take(60).toList()
        assertTrue(birthdays.zipWithNext().all { (one, next) -> one != next })
        assertEquals(Voyage.CANDLES.toSet(), birthdays.toSet())
    }

    @Test
    fun `playing a later stop of an earlier ride again changes nothing on this one`() {
        val voyage = after(*story)
        assertEquals(voyage, voyage.finished(Stop.PARTY, packed))
    }

    @Test
    fun `a cake made ahead of the train waits for it, and the pumpkin patch brings only the friends`() {
        val nextRide = after(*story)
        val ahead = nextRide.finished(Stop.BAKERY, Luggage(cake = cake))
        assertEquals("the train itself does not move", Stop.PATCH, ahead.train)
        assertEquals(1, ahead.ride)
        assertEquals(cake, Voyage.decode(Voyage.encode(ahead)).luggage.cake)
        val atTheBakery = ahead.finished(Stop.PATCH, ahead.luggage.copy(friends = listOf(cow)))
        assertEquals(Stop.BAKERY, atTheBakery.train)
        assertEquals(packed, atTheBakery.luggage)
    }

    @Test
    fun `a half painted cake ahead of the train is kept too, and brings no friends`() {
        val half = cake.copy(candles = 0)
        val nextRide = after(*story)
        val ahead = nextRide.keeping(Stop.BAKERY, packed.copy(cake = half))
        assertEquals(Luggage(cake = half), ahead.luggage)
    }

    @Test
    fun `a party ahead of the train begins no ride and leaves the cake`() {
        val ahead = after(*story).finished(Stop.BAKERY, Luggage(cake = cake))
        assertEquals(ahead, ahead.finished(Stop.PARTY, packed))
    }

    @Test
    fun `a friend added on this device travels like any other, and a deleted one is nowhere any more`() {
        val own = Passenger.Own(3)
        val voyage = Voyage(birthday = own).finished(Stop.PATCH, packed.copy(friends = listOf(cow, own)))
        assertEquals(voyage, Voyage.decode(Voyage.encode(voyage)))
        val without = voyage.without(own)
        assertEquals(listOf(cow), without.luggage.friends)
        assertEquals(Voyage.MANGO, without.birthday)
        assertFalse("\"number\"" in Voyage.encode(without))
    }

    @Test
    fun `it goes on where it stopped`() {
        val voyage = after(Stop.PATCH, Stop.BAKERY)
        assertEquals(voyage, Voyage.decode(Voyage.encode(voyage)))
        assertEquals(Voyage(), Voyage.decode("{}"))
    }

    @Test
    fun `however long a child paints, the cake stays small enough to keep`() {
        val painted = (0..5_000).fold(Cake(layers = 1).begin(WordId("red"), Dot(0f, 0f))) { now, nth ->
            now.draw(Dot(nth % 2 * 0.5f, 0.5f)).with(Topping("🍓", Dot(0.5f, 0.5f)))
        }
        assertEquals(Cake.MOST_DOTS, painted.lines.sumOf { it.dots.size })
        assertEquals(Cake.MOST_TOPPINGS, painted.toppings.size)
    }
}
