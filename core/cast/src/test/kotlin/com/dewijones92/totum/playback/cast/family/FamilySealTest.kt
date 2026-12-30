package com.dewijones92.totum.playback.cast.family

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FamilySealTest {
    private val seal = FamilySeal("a secret of two devices")
    private val long = Random(1).nextBytes(200_000).joinToString("") { "%02x".format(it) }

    @Test
    fun `what was sealed is opened by the same secret, for the same use and number, however long it is`() {
        listOf("", "pause 🎵", long).forEach { text ->
            val parts = seal.seal(FamilySeal.Of.ORDER, "n1", text)

            assertEquals(text, seal.open(FamilySeal.Of.ORDER, "n1", parts))
            assertNull("another secret", FamilySeal("another").open(FamilySeal.Of.ORDER, "n1", parts))
            assertNull("another number", seal.open(FamilySeal.Of.ORDER, "n2", parts))
            assertNull("another use", seal.open(FamilySeal.Of.ANSWER, "n1", parts))
            assertNull("another use", seal.open(FamilySeal.Of.STATE, "n1", parts))
        }
    }

    @Test
    fun `no part can be changed, left out, added or moved`() {
        val parts = seal.seal(FamilySeal.Of.STATE, "n1", long)
        assertTrue("${parts.size} parts", parts.size > 1)
        val changed = (if (parts[0].first() == 'A') 'B' else 'A') + parts[0].drop(1)

        val spoilt = listOf(
            listOf(changed) + parts.drop(1),
            parts.dropLast(1),
            parts + parts.last(),
            parts.reversed(),
            emptyList(),
            listOf("no letter"),
        )

        spoilt.forEach { assertNull(seal.open(FamilySeal.Of.STATE, "n1", it)) }
    }

    @Test
    fun `a small letter that would unpack to more than there is room for is not opened`() {
        val most = "a".repeat(FamilySeal.MOST_TEXT_BYTES)

        assertTrue(seal.open(FamilySeal.Of.ORDER, "n1", seal.seal(FamilySeal.Of.ORDER, "n1", most)) == most)
        val tooMuch = seal.seal(FamilySeal.Of.ORDER, "n1", most + "a")
        assertEquals("it is small on its way", 1, tooMuch.size)
        assertNull(seal.open(FamilySeal.Of.ORDER, "n1", tooMuch))
    }

    @Test
    fun `nothing readable is left in what is passed on`() {
        val sealed = seal.seal(FamilySeal.Of.ORDER, "n1", "The Otter Song").joinToString("")

        assertFalse("Otter" in sealed)
    }

    @Test
    fun `a number is good once, and for half a minute`() {
        var now = 0L
        val numbers = FamilyNumbers { now }
        val first = numbers.current()
        assertEquals("the same one while nobody used it", first, numbers.current())

        assertTrue(numbers.use(first))
        val second = numbers.current()
        assertFalse(numbers.use(first))
        assertFalse(numbers.use("made up"))
        now += FamilyNumbers.LAST_MS
        assertFalse(numbers.use(second))
    }
}
