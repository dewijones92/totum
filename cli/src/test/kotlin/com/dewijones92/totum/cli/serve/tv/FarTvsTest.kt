package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.playback.cast.HttpReply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FarTvsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private var now = 1_000_000L
    private val file by lazy { File(tmp.root, "targets/far-tvs.json") }

    private fun started() = FarTvs(file, { now }, pollWaitMs = 0)

    private fun FarTvs.hello(tv: String, name: String, mark: String = "1a", isMine: Boolean = true): Int {
        val status = (link.replyToGuest(tv, "hello", "name=$name&tab=t1", tv) as HttpReply.Bytes).status
        letIn(tv, mark, isMine)
        return status
    }

    private fun FarTvs.names() = known().associate { it.id to it.name }

    @Test
    fun `a TV that called is known while it is off, over a restart and under its newest name`() {
        val before = started()
        assertEquals(200, before.hello("tv-a", "Kitchen"))
        before.hello("tv-b", "Attic")
        assertTrue(before.isHere("tv-a"))
        now += FarTvs.HEARD_WITHIN_MS
        assertFalse(before.isHere("tv-a"))

        val after = started()
        assertEquals(mapOf("tv-a" to "Kitchen", "tv-b" to "Attic"), after.names())
        after.hello("tv-a", "Porch")
        assertEquals(mapOf("tv-a" to "Porch", "tv-b" to "Attic"), started().names())
    }

    @Test
    fun `a TV that was taken back is not known again because another one calls`() {
        val tvs = started()
        tvs.hello("tv-a", "Kitchen")
        val path = checkNotNull(tvs.give("tv-a", "http://pi:1/c/$SESSION/x.mp3")) { "it was given nothing" }
        assertEquals("/c/$SESSION/x.mp3", path)

        assertEquals("tv-a~1a", tvs.forget("tv-a"))
        assertNull("and only once", tvs.forget("tv-a"))
        tvs.hello("tv-b", "Attic")

        assertEquals(listOf("tv-b"), tvs.known().map { it.id })
        assertEquals(listOf("tv-b"), started().known().map { it.id })
        assertFalse(tvs.isGiven("tv-a", SESSION))
    }

    @Test
    fun `a TV may fetch what it was given, the last four, and nothing that another was given`() {
        val tvs = started()
        val sessions = (1..5).map { "$it".repeat(16) }
        sessions.forEach { tvs.give("tv-a", "http://pi:1/c/$it/manifest.mpd") }

        assertEquals(sessions.drop(1), sessions.filter { tvs.isGiven("tv-a", it) })
        assertEquals(emptyList<String>(), sessions.filter { tvs.isGiven("tv-b", it) })
        assertNull("an address of another kind", tvs.give("tv-a", "http://pi:1/y/abc.webm"))
    }

    @Test
    fun `a list that cannot be read is put aside, and the TVs are known again when they call`() {
        file.parentFile.mkdirs()
        file.writeText("[{\"id\":")

        val tvs = started()
        assertEquals(emptyList<FarTv>(), tvs.known())
        tvs.hello("tv-a", "Kitchen")

        assertEquals(listOf("tv-a"), started().known().map { it.id })
        assertTrue(file.parentFile.listFiles().orEmpty().any { "unreadable" in it.name })
    }

    @Test
    fun `it is no place to play until the gate has said that it is let in`() {
        val tvs = started()
        tvs.link.replyToGuest("tv-a", "hello", "name=Kitchen", "tv-a")
        assertEquals(emptyList<FarTv>(), tvs.known())
        assertEquals(listOf("tv-a"), tvs.called())

        assertNull("no stay came before it", tvs.letIn("tv-a", "1a", isMine = false))

        assertEquals("tv-a~1a", tvs.known().single().keptAs)
    }

    @Test
    fun `each stay keeps its queue under its own name, and only a TV that stays mine goes on with the one it has`() {
        fun nextStay(wasMine: Boolean, isMine: Boolean): Pair<String?, String?> {
            val tvs = started()
            tvs.forget("tv-a")
            tvs.hello("tv-a", "Kitchen", mark = "1a", isMine = wasMine)
            checkNotNull(tvs.give("tv-a", "http://pi:1/c/$SESSION/x.mp3")) { "it was given nothing" }
            val over = started().letIn("tv-a", "2b", isMine)
            assertEquals(over, tvs.letIn("tv-a", "2b", isMine))
            assertEquals("what it was given goes with the stay", over == null, tvs.isGiven("tv-a", SESSION))
            return over to started().known().single().keptAs
        }

        assertEquals("tv-a~1a" to "tv-a~2b", nextStay(wasMine = false, isMine = false))
        assertEquals("tv-a~1a" to "tv-a~2b", nextStay(wasMine = false, isMine = true))
        assertEquals("tv-a~1a" to "tv-a~2b", nextStay(wasMine = true, isMine = false))
        assertEquals(null to "tv-a~1a", nextStay(wasMine = true, isMine = true))
    }

    private companion object {
        const val SESSION = "0123456789abcdef"
    }
}
