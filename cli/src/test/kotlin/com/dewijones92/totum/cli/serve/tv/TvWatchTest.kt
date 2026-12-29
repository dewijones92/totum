package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.tv.TvStay
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
    private val saved = mutableSetOf<String>()
    private val ended = mutableListOf<String>()
    private val queues = object : TvQueues {
        override fun saved() = saved.toSet()
        override fun end(keptAs: String, why: String) {
            ended += keptAs
        }
    }
    private val watch = TvWatch(tvs, door, { standing }, queues)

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
        assertEquals(emptyList<String>(), ended)
    }

    @Test
    fun `taking its token back ends its calls and takes it off the list, once`() {
        assertEquals(false, lookEndsACall())

        standing = Standing.Over

        assertTrue(lookEndsACall())
        watch.look()
        assertEquals(listOf("tv-a~mark 1"), ended)
        assertEquals(emptyList<FarTv>(), tvs.known())
    }

    @Test
    fun `a new token ends what runs with the old one, and the TV stays`() {
        assertEquals(false, lookEndsACall())

        standing = Standing.LetIn("mark 2", TvStay.Mine)

        assertTrue(lookEndsACall())
        assertEquals(false, lookEndsACall())
        assertEquals(listOf("tv-a"), tvs.known().map { it.id })
        assertEquals(emptyList<String>(), ended)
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

    @Test
    fun `a visit after a visit ends the queue of the first, though nobody looked in between`() {
        standing = Standing.LetIn("mark 1", TvStay.Visit(now))
        watch.look()

        standing = Standing.LetIn("mark 2", TvStay.Visit(now))
        watch.look()
        watch.look()

        assertEquals(listOf("tv-a~mark 1"), ended)
        assertEquals("tv-a~mark 2", tvs.known().single().keptAs)
    }

    @Test
    fun `the same over a restart, since the last stay is on the disk`() {
        standing = Standing.LetIn("mark 1", TvStay.Visit(now))
        watch.look()

        val restarted = FarTvs(file, { now }, pollWaitMs = 0)
        TvWatch(restarted, TvDoor(), { Standing.LetIn("mark 2", TvStay.Visit(now)) }, queues).look()

        assertEquals(listOf("tv-a~mark 1"), ended)
    }

    @Test
    fun `the call that asks for the look is not ended by it`() {
        watch.look()
        val call = door.enter("tv-a", TvDoor.Kind.OTHER) as TvDoor.Entry.In
        standing = Standing.LetIn("mark 2", TvStay.Mine)

        watch.lookAt("tv-a", asks = Thread.currentThread())

        assertEquals(false, Thread.currentThread().isInterrupted)
        call.leave()
    }

    @Test
    fun `a queue left behind goes when its stay is over, and stays while that is not known`() {
        saved += setOf("tv-b~mark 1", "tv-a~mark 0", "tv-a~mark 1", "bar", "tv-of-somebody-else")
        standing = Standing.NotKnown("no answer")
        watch.look()
        assertEquals(emptyList<String>(), ended)

        standing = Standing.LetIn("mark 1", TvStay.Mine)
        watch.look()
        assertEquals("the TV has another queue now", listOf("tv-a~mark 0"), ended)

        saved -= "tv-a~mark 0"
        ended.clear()
        val other = TvWatch(tvs, door, { if (it == "tv-b") Standing.Over else standing }, queues)
        other.look()
        assertEquals(listOf("tv-b~mark 1"), ended)
    }

    @Test
    fun `only the gate's own word that a TV is over counts as over`() {
        fun saidOf(code: Int, body: String): Standing = MockWebServer().use { gate ->
            gate.enqueue(MockResponse.Builder().code(code).body(body).build())
            gate.start()
            TotumAuthStanding("${gate.url("/")}", clock = { now }).of("tv-a")
        }

        assertEquals(Standing.Over, saidOf(410, """{"over": true}"""))
        assertEquals(Standing.LetIn("1a", TvStay.Mine), saidOf(200, """{"mark": "1a", "stay": "mine", "leftS": 9}"""))
        listOf(
            saidOf(404, ""),
            saidOf(404, """{"over": true}"""),
            saidOf(410, ""),
            saidOf(410, "<html>Gone</html>"),
            saidOf(410, "{}"),
            saidOf(200, """{"over": true}"""),
            saidOf(200, "<html>Sign in</html>"),
            saidOf(200, """{"mark": "../x"}"""),
            saidOf(502, ""),
            TotumAuthStanding("http://localhost:1", clock = { now }).of("tv-a"),
        ).forEach { assertTrue("$it", it is Standing.NotKnown) }
    }
}
