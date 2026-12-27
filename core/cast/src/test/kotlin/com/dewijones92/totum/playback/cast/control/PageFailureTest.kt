package com.dewijones92.totum.playback.cast.control

import com.dewijones92.totum.playback.cast.ScreenPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageFailureTest {

    private val page = String(ScreenPage.bundled())

    @Test
    fun `only what the page marks as not playable is a failure`() {
        assertNull(PageFailure.read("play needs a click: the user has not touched the page"))
        assertNull(PageFailure.read("shaka 1002"))
        assertNull(PageFailure.read("capabilities HEVC: not known"))
        val told = PageFailure.read("cannot-play:FORMAT:shaka 4032")
        assertEquals(PageFailure(PageFailure.Kind.FORMAT, "shaka 4032"), told)
    }

    @Test
    fun `what goes over the wire is read back, and a kind this side does not know still counts`() {
        PageFailure.Kind.entries.forEach { kind ->
            val failure = PageFailure(kind, "shaka 3016: decode")
            assertEquals(failure, PageFailure.read(failure.onTheWire()))
        }
        assertEquals(PageFailure(PageFailure.Kind.OTHER, "x"), PageFailure.read("cannot-play:SOMETHING_NEW:x"))
    }

    @Test
    fun `the page uses the same mark and only kinds that are known here`() {
        assertTrue(page.contains("'${PageFailure.MARK}'"))
        val known = PageFailure.Kind.entries.map { it.name }.toSet()
        val used = Regex("'([A-Z]+)'").findAll(page.lines().filter { "cannotPlay(" in it }.joinToString("\n"))
            .map { it.groupValues[1] }.toSet()
        assertTrue("the page says $used, known are $known", used.isNotEmpty() && known.containsAll(used))
    }
}
