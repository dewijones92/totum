package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriverTest {
    @Test
    fun `without a name and a face there is no driver`() {
        assertFalse(Driver().there)
        assertFalse(Driver().named("  ").there)
        assertTrue(Driver().named("Pippin").there)
        assertTrue(Driver().drawnAs("🐶").there)
    }

    @Test
    fun `a name is one short line`() {
        assertEquals("Pippin the", Driver().named(" Pip\npin the").name)
        assertEquals(Driver.MOST_LETTERS, Driver().named("a".repeat(100)).name.length)
    }

    @Test
    fun `there is one face at a time`() {
        assertEquals(Driver("Pippin", Face.PHOTO), Driver("Pippin").drawnAs("🐶").photographed())
        assertEquals(Driver("Pippin", Face.ANIMAL, "🐶"), Driver("Pippin").photographed().drawnAs("🐶"))
    }

    @Test
    fun `it is read back as it was written`() {
        val driver = Driver("Pippin").drawnAs("🦖")
        assertEquals(driver, Driver.decode(Driver.encode(driver)))
        assertEquals("something newer is ignored", Driver("Pippin"), Driver.decode("""{"name":"Pippin","hat":"red"}"""))
    }

    @Test
    fun `the hello is no word of the games`() {
        assertFalse(Words.all.any { it.id == Driver.HELLO.word })
        val with = Rounds(KidsSettings(), recorded = setOf(Driver.HELLO))
        assertEquals(Rounds(KidsSettings()).games, with.games)
    }

    @Test
    fun `the circle never leaves the photo, however it is moved`() {
        val cut = Cut(wide = 900, high = 1200)
        assertEquals(900, cut.pixels)
        assertEquals(0 to 150, cut.left to cut.top)
        listOf(-9f, 9f).forEach { far ->
            listOf(1f, 2.5f, 99f, 0.1f).forEach { closer ->
                val moved = cut.seenFrom(closer).moved(far, far)
                assertTrue("$moved", moved.left >= 0 && moved.left + moved.pixels <= 900)
                assertTrue("$moved", moved.top >= 0 && moved.top + moved.pixels <= 1200)
            }
        }
    }

    @Test
    fun `dragging the photo to the right shows more of its left`() {
        val near = Cut(wide = 1000, high = 1000).seenFrom(2f)
        assertEquals(250, near.left)
        assertEquals(150, near.moved(right = 0.2f, down = 0f).left)
    }
}
