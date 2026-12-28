package com.dewijones92.totum.kids.mango

import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.Luggage
import com.dewijones92.totum.kids.Stop
import com.dewijones92.totum.kids.Voyage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WardrobeTest {
    private fun Voyage.rides(times: Int) =
        (0 until times * Stop.entries.size).fold(this) { voyage, _ -> voyage.finished(voyage.train, Luggage()) }

    @Test
    fun `no stop gives more than one thing, Mango puts it on, and one round fills the box`() {
        val steps = generateSequence(Voyage()) { it.finished(it.train, Luggage()) }
            .take(Stop.entries.size + 1)
            .toList()
            .zipWithNext()
        assertEquals(Treasure.entries.toSet(), steps.last().second.wardrobe.box)
        steps.forEach { (before, after) ->
            val found = after.wardrobe.box - before.wardrobe.box
            if (found.isEmpty()) return@forEach
            assertEquals(1, found.size)
            assertEquals(before.train, found.single().from)
            assertTrue(found.single() in after.wardrobe.worn)
        }
    }

    @Test
    fun `nothing is ever taken away, and a full box stays as it is`() {
        val full = Voyage().rides(2)
        assertEquals(Treasure.entries.toSet(), full.wardrobe.box)
        assertEquals(full.wardrobe, full.rides(3).wardrobe)
    }

    @Test
    fun `one hat at a time, and a touch on it takes it off`() {
        val full = Chapter.BIRTHDAY.stops.fold(Wardrobe(), Wardrobe::after)
        val capped = full.touched(Treasure.DRIVERS_CAP)
        assertEquals(Treasure.DRIVERS_CAP, capped.wearing(Wears.ON_THE_HEAD))
        assertEquals("the goggles stay on", Treasure.GOGGLES, capped.wearing(Wears.OVER_THE_EYES))
        assertEquals(null, capped.touched(Treasure.DRIVERS_CAP).wearing(Wears.ON_THE_HEAD))
        assertEquals(full.box, capped.box)
    }

    @Test
    fun `what is not in the box yet cannot be put on`() {
        assertEquals(Wardrobe(), Wardrobe().touched(Treasure.CROWN))
    }

    @Test
    fun `the clothes are kept with the journey, and a journey from before has an empty box`() {
        val voyage = Voyage().rides(1)
        assertEquals(voyage, Voyage.decode(Voyage.encode(voyage)))
        assertEquals(Wardrobe(), Voyage.decode("""{"ride":2}""").wardrobe)
    }
}
