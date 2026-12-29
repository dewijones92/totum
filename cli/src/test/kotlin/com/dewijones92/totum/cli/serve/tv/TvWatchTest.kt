package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.tv.TvStay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TvWatchTest {

    private var now = 1_000_000L
    private var standing: Standing = Standing.LetIn("mark 1", TvStay.Mine)
    private val file = Files.createTempDirectory("far-tvs").resolve("far-tvs.json").toFile()
    private val tvs = FarTvs(file, { now }, pollWaitMs = 0)
    private val door = TvDoor()
    private val takenBack = mutableListOf<String>()
    private val watch = TvWatch(tvs, door, { standing }) { takenBack += it }

    init {
        assertEquals(200, (tvs.link.replyToGuest("tv-a", "hello", "name=Attic", "tv-a") as HttpReply.Bytes).status)
    }

    /** Whether a call of the TV that runs on this thread was ended by the look. */
    private fun lookEndsACall(): Boolean {
        val call = door.enter("tv-a", TvDoor.Kind.STREAM) as TvDoor.Entry.In
        watch.look()
        val isEnded = Thread.currentThread().isInterrupted
        call.leave()
        assertEquals("leaving takes the interrupt with it", false, Thread.currentThread().isInterrupted)
        return isEnded
    }

    @Test
    fun `while its token stands nothing is ended`() {
        repeat(3) { assertEquals(false, lookEndsACall()) }
        assertEquals(emptyList<String>(), takenBack)
    }

    @Test
    fun `taking its token back ends its calls and takes it off the list, once`() {
        assertEquals(false, lookEndsACall())

        standing = Standing.TakenBack

        assertTrue(lookEndsACall())
        watch.look()
        assertEquals(listOf("tv-a"), takenBack)
        assertEquals(emptyList<FarTv>(), tvs.known())
    }

    @Test
    fun `a new token ends what runs with the old one, and the TV stays`() {
        assertEquals(false, lookEndsACall())

        standing = Standing.LetIn("mark 2", TvStay.Mine)

        assertTrue(lookEndsACall())
        assertEquals(false, lookEndsACall())
        assertEquals(listOf("tv-a"), tvs.known().map { it.id })
        assertEquals(emptyList<String>(), takenBack)
    }

    @Test
    fun `a gate that does not answer for a moment ends nothing, and one that stays away ends it within a minute`() {
        assertEquals(false, lookEndsACall())
        standing = Standing.NotKnown("no answer")
        assertEquals(false, lookEndsACall())
        now += TvWatch.EVERY_MS
        standing = Standing.LetIn("mark 1", TvStay.Visit(now))
        assertEquals(false, lookEndsACall())

        standing = Standing.NotKnown("no answer")
        assertEquals(false, lookEndsACall())
        now += TvWatch.DOUBT_MS
        assertTrue(lookEndsACall())

        assertTrue(TvWatch.DOUBT_MS + TvWatch.EVERY_MS <= 60_000)
        assertEquals("the TV is still known", listOf("tv-a"), tvs.known().map { it.id })
    }
}
