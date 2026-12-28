package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.Rung
import com.dewijones92.totum.playback.cast.control.SoundChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SendingMemoryTest {

    private class Kept(var text: String? = null) : MemoryStore {
        override fun load() = text
        override fun save(text: String) {
            this.text = text
        }
    }

    private val store = Kept()
    private var clock = 1_000L
    private val hevc = FileKind("video/mp4", "hvc1")
    private val avc = FileKind("video/mp4", "avc1")

    private fun memory() = SendingMemory(store) { clock }

    private fun refusedAndThenPlayed(says: String? = "its list") = memory().apply {
        refused(TV, says, hevc, Rung.ORIGINAL)
        worked(TV, hevc, Rung.PIECES)
    }

    @Test
    fun `a refusal counts once another way has played, for that device and that kind, also after a restart`() {
        refusedAndThenPlayed()
        val later = memory()

        assertEquals(setOf(Rung.ORIGINAL), later.refusedBy(TV, "its list", hevc))
        assertEquals(emptySet<Rung>(), later.refusedBy(TV, "its list", avc))
        assertEquals(emptySet<Rung>(), later.refusedBy("Another TV", "its list", hevc))
    }

    @Test
    fun `when nothing played, nothing is held against the device`() {
        val memory = memory()
        memory.refused(TV, null, hevc, Rung.ORIGINAL)
        memory.notPlayed(TV)
        memory.worked(TV, hevc, Rung.PIECES)

        assertEquals(emptySet<Rung>(), memory.refusedBy(TV, null, hevc))
        assertNull(store.text)
    }

    @Test
    fun `it is forgotten when the device lists something else, and one that says nothing keeps it`() {
        refusedAndThenPlayed()
        assertEquals(setOf(Rung.ORIGINAL), memory().refusedBy(TV, null, hevc))

        assertEquals(emptySet<Rung>(), memory().refusedBy(TV, "a longer list", hevc))
        assertEquals("for good", emptySet<Rung>(), memory().refusedBy(TV, "its list", hevc))
    }

    @Test
    fun `it is forgotten after two weeks`() {
        refusedAndThenPlayed()

        clock += SendingMemory.FORGOTTEN_AFTER_MS - 1
        assertEquals(setOf(Rung.ORIGINAL), memory().refusedBy(TV, "its list", hevc))
        clock += 1
        assertEquals(emptySet<Rung>(), memory().refusedBy(TV, "its list", hevc))
    }

    @Test
    fun `the original that plays again clears what was held against it`() {
        val memory = refusedAndThenPlayed()

        memory.refused(TV, "its list", hevc, Rung.PIECES)
        memory.worked(TV, hevc, Rung.ORIGINAL)

        assertEquals(setOf(Rung.PIECES), memory.refusedBy(TV, "its list", hevc))
    }

    @Test
    fun `the choice for the sound stays, and starts afresh with that device`() {
        refusedAndThenPlayed().choose(TV, SoundChoice.ORIGINAL)
        clock += 10 * SendingMemory.FORGOTTEN_AFTER_MS

        assertEquals(SoundChoice.ORIGINAL, memory().choiceFor(TV))
        assertNull(memory().choiceFor("Another TV"))
        assertEquals(emptySet<Rung>(), memory().refusedBy(TV, "its list", hevc))
    }

    @Test
    fun `what cannot be read is no reason to fail`() {
        store.text = "{\"refusals\": 7"

        assertEquals(emptySet<Rung>(), memory().refusedBy(TV, null, hevc))
    }

    private companion object {
        const val TV = "a TV"
    }
}
