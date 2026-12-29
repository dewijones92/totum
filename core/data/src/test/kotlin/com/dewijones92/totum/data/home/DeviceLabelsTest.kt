package com.dewijones92.totum.data.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceLabelsTest {

    private val tablet = SignedInDevice("a1", "Acme Tab 5 (a3f9)")
    private val twin = SignedInDevice("b2", "Acme Tab 5 (77c1)")
    private val tv = SignedInDevice("tv1", "Living room")
    private val kitchen = DeviceMark("Kitchen tablet", "🍳", "Lives on the shelf")
    private val labels = DeviceLabels().put(tablet, kitchen)

    @Test
    fun `a label belongs to one device, is replaced by the next one and goes when it is emptied`() {
        assertEquals(kitchen, labels.of("a1"))
        assertNull(labels.of("b2"))

        val renamed = labels.put(tablet, DeviceMark("  Playroom "))
        assertEquals(DeviceMark("Playroom"), renamed.of("a1"))
        assertEquals(DeviceLabels(), renamed.put(tablet, DeviceMark("  ")))
    }

    @Test
    fun `a label follows its device to a new sign-in, also under a new name, by the letters in it`() {
        val again = SignedInDevice("a2", "Kitchen (a3f9)")

        val followed = labels.following(listOf(twin, again))

        assertEquals(kitchen, followed.of("a2"))
        assertNull(followed.of("a1"))
        assertNull("a twin of the same model has other letters", followed.of("b2"))
    }

    @Test
    fun `a label stays where it is while its own sign-in is still there, and when nobody has its letters`() {
        val sameLetters = SignedInDevice("a2", "Other (a3f9)")

        assertEquals(labels, labels.following(listOf(tablet, sameLetters)))
        assertEquals("signed out, and may come back", labels, labels.following(listOf(twin)))
        assertEquals("a list that is empty", labels, labels.following(emptyList()))
    }

    @Test
    fun `a device without letters in its name never takes the label of another without`() {
        val onTheTv = DeviceLabels().put(tv, kitchen)

        assertEquals(onTheTv, onTheTv.following(listOf(SignedInDevice("tv2", "Bedroom"))))
    }

    @Test
    fun `the label the new sign-in was given already wins over the old one`() {
        val again = SignedInDevice("a2", "Acme Tab 5 (a3f9)")
        val both = labels.put(again, DeviceMark("New"))

        assertEquals("New", both.following(listOf(again)).of("a2")?.label)
    }

    @Test
    fun `a restore brings what is missing and leaves what is labelled here`() {
        val saved = DeviceLabels().put(tablet.copy(id = "a0"), DeviceMark("Old")).put(twin, DeviceMark("Twin"))

        val restored = labels.withRestored(saved)

        assertEquals(kitchen, restored.of("a1"))
        assertEquals("Twin", restored.of("b2")?.label)
        assertEquals(2, restored.devices.size)
        assertEquals("once more changes nothing", restored, restored.withRestored(saved))
    }

    @Test
    fun `what is too long is cut and there is an end to how many`() {
        val long = "x".repeat(2_000)
        val one = DeviceLabels().put(tablet, DeviceMark(long, long, long)).of("a1")!!
        assertEquals(DeviceLabels.LONGEST_LABEL, one.label.length)
        assertEquals(DeviceLabels.LONGEST_NOTE, one.note.length)
        assertTrue(one.emoji.length < 20)

        val full = (1..100).fold(DeviceLabels()) { all, n -> all.put(SignedInDevice("s$n", "x"), kitchen) }
        assertEquals(DeviceLabels.MOST, full.devices.size)
        assertEquals(kitchen, full.of("s100"))
    }

    @Test
    fun `the redactor is given the words, and a log gets none of them`() {
        assertEquals(setOf("Kitchen tablet", "Lives on the shelf"), labels.words)
        listOf("Kitchen", "shelf").forEach { assertFalse(it, it in "${labels.of("a1")}") }
    }
}
