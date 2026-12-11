package com.dewijones92.totum.data.targets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetColoursTest {

    private val homeNames = listOf(
        "LG S65Q(A4)",
        "dprofy Soundmic",
        "Kodi",
        "Kodi DLNA",
        "LG TV",
        "LG AirPlay",
        "Living Room",
    )

    private fun device(id: String, name: String) = Target(id, name, TargetKind.TV)

    @Test
    fun `a device's colour depends on its name alone, not its id, the others listed or the order they arrive in`() {
        val onOnePhone = TargetColours.resolve(
            homeNames.mapIndexed { index, name -> device("id-$index", name) },
            emptyMap(),
        )
        val onAnotherPhone = TargetColours.resolve(
            homeNames.reversed().mapIndexed { index, name -> device("other-$index", name) },
            emptyMap(),
        )

        homeNames.forEachIndexed { index, name ->
            val reversedIndex = homeNames.lastIndex - index
            assertEquals(
                "$name is the same colour on both phones",
                onOnePhone.getValue("id-$index"),
                onAnotherPhone.getValue("other-$reversedIndex"),
            )
        }
    }

    @Test
    fun `the same name always gives the same colour, whatever its case or spacing`() {
        val plain = TargetColours.forName("LG TV")

        assertEquals(plain, TargetColours.forName("LG TV"))
        assertEquals(plain, TargetColours.forName("  lg   tv "))
        assertNotEquals(plain, TargetColours.forName("LG TV 2"))
    }

    @Test
    fun `a name only ever gets a colour from the palette, and never the phone's`() {
        val names = homeNames + (0 until 500).map { "Device $it" } + listOf("", " ", "電視", "🔌 Speaker")

        names.forEach { name ->
            val colour = TargetColours.forName(name)
            assertTrue("$name -> ${colour.toString(16)} is in the palette", colour in TargetColours.palette)
            assertNotEquals("$name must not be given the phone's colour", TargetColours.PHONE, colour)
        }
    }

    @Test
    fun `the devices on the home network all get a colour of their own`() {
        val colours = homeNames.map { TargetColours.forName(it) }

        assertEquals("every home device is told apart: $colours", homeNames.size, colours.toSet().size)
    }

    @Test
    fun `a thousand different names use the whole palette, none of it starved`() {
        val used = (0 until 1000).map { TargetColours.forName("Device $it") }.groupingBy { it }.eachCount()

        assertEquals("every swatch is used", TargetColours.palette.size, used.size)
        val fair = 1000.0 / TargetColours.palette.size
        used.forEach { (colour, count) ->
            assertTrue(
                "${colour.toString(16)} used $count times against a fair $fair",
                count > fair / 2 && count < fair * 2,
            )
        }
    }

    @Test
    fun `the phone keeps its own tangerine and every listed device is painted from its name`() {
        val tv = device("tv", "LG TV")
        val resolved = TargetColours.resolve(listOf(tv), emptyMap())

        assertEquals(TargetColours.PHONE, resolved.getValue(TargetColours.PHONE_ID))
        assertEquals(TargetColours.forName("LG TV"), resolved.getValue("tv"))
    }

    @Test
    fun `a deliberate choice wins over the name, for that device only, and clearing it brings the name back`() {
        val tv = device("tv", "LG TV")
        val bar = device("bar", "Soundmic")
        val chosen = TargetColours.palette.first { it != TargetColours.forName("LG TV") }

        val withChoice = TargetColours.resolve(listOf(tv, bar), mapOf("tv" to chosen))
        val cleared = TargetColours.resolve(listOf(tv, bar), emptyMap())

        assertEquals(chosen, withChoice.getValue("tv"))
        assertEquals(TargetColours.forName("Soundmic"), withChoice.getValue("bar"))
        assertEquals(TargetColours.forName("LG TV"), cleared.getValue("tv"))
    }

    @Test
    fun `a choice made for a device that is not listed now is not lost, it is simply not used yet`() {
        val chosen = TargetColours.palette[3]

        val without = TargetColours.resolve(emptyList(), mapOf("tv" to chosen))
        val with = TargetColours.resolve(listOf(device("tv", "LG TV")), mapOf("tv" to chosen))

        assertTrue("tv" !in without)
        assertEquals(chosen, with.getValue("tv"))
    }

    @Test
    fun `a device with no colour yet is the phone's, as every surface asks it`() {
        val painted = mapOf("tv" to TargetColours.palette[2])

        assertEquals(TargetColours.palette[2], TargetColours.of(painted, "tv"))
        assertEquals(TargetColours.PHONE, TargetColours.of(painted, "bar"))
        assertEquals(TargetColours.PHONE, TargetColours.of(emptyMap(), TargetColours.PHONE_ID))
    }

    @Test
    fun `two listed devices sharing a colour are reported, so a clash can be seen in a diagnostics report`() {
        val a = device("a", "LG TV")
        val b = device("b", "lg tv")
        val c = device("c", "Kodi")

        val clashes = TargetColours.clashes(listOf(a, b, c), TargetColours.resolve(listOf(a, b, c), emptyMap()))

        assertEquals(listOf(listOf("a", "b")), clashes)
    }
}
