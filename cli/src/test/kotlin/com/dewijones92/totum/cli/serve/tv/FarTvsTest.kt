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

    private fun FarTvs.hello(tv: String, name: String) =
        (link.replyToGuest(tv, "hello", "name=$name&tab=t1", tv) as HttpReply.Bytes).status

    @Test
    fun `a TV that called is known while it is off, over a restart and under its newest name`() {
        val before = started()
        assertEquals(200, before.hello("tv-a", "Kitchen"))
        before.hello("tv-b", "Attic")
        assertTrue(before.isHere("tv-a"))
        now += FarTvs.HEARD_WITHIN_MS
        assertFalse(before.isHere("tv-a"))

        val after = started()
        assertEquals(setOf(FarTv("tv-a", "Kitchen"), FarTv("tv-b", "Attic")), after.known().toSet())
        after.hello("tv-a", "Porch")
        assertEquals(setOf(FarTv("tv-a", "Porch"), FarTv("tv-b", "Attic")), started().known().toSet())
    }

    @Test
    fun `a TV that was taken back is not known again because another one calls`() {
        val tvs = started()
        tvs.hello("tv-a", "Kitchen")
        val path = checkNotNull(tvs.give("tv-a", "http://pi:1/c/$SESSION/x.mp3")) { "it was given nothing" }
        assertEquals("/c/$SESSION/x.mp3", path)

        assertTrue(tvs.forget("tv-a"))
        assertFalse("and only once", tvs.forget("tv-a"))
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

    private companion object {
        const val SESSION = "0123456789abcdef"
    }
}
