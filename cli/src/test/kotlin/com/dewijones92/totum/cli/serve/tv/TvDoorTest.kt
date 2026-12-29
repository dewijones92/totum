package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.cli.serve.tv.TvDoor.Kind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class TvDoorTest {

    private val door = TvDoor()
    private val threads = mutableListOf<Thread>()
    private val ended = CopyOnWriteArrayList<String>()

    @After
    fun tidy() = threads.forEach {
        it.interrupt()
        it.join(WAIT_MS)
    }

    private fun hang(tv: String, kind: Kind, name: String): Thread {
        val isIn = CountDownLatch(1)
        val caller = thread {
            val entry = door.enter(tv, kind)
            isIn.countDown()
            if (entry !is TvDoor.Entry.In) return@thread
            try {
                Thread.sleep(FOREVER_MS)
            } catch (_: InterruptedException) {
                ended += name
            } finally {
                entry.leave()
            }
        }
        threads += caller
        check(isIn.await(WAIT_MS, TimeUnit.MILLISECONDS)) { "$name never got an answer" }
        return caller
    }

    @Test
    fun `a TV has one poll and two streams, and the newest takes the place of the oldest`() {
        val first = hang("a", Kind.POLL, "poll 1")
        val streams = listOf(1, 2).map { hang("a", Kind.STREAM, "stream $it") }
        hang("b", Kind.POLL, "the other TV's")
        assertEquals(emptyList<String>(), ended.toList())

        hang("a", Kind.POLL, "poll 2")
        first.join(WAIT_MS)
        assertEquals(listOf("poll 1"), ended.toList())

        hang("a", Kind.STREAM, "stream 3")
        streams.first().join(WAIT_MS)
        assertEquals(listOf("poll 1", "stream 1"), ended.toList())
    }

    @Test
    fun `there is room for four TVs, and never for more calls than threads were set aside`() {
        ('a'..'d').forEach { hang("$it", Kind.POLL, "$it") }

        assertTrue(door.enter("e", Kind.POLL) is TvDoor.Entry.Refused)
        assertEquals(setOf("a", "b", "c", "d"), door.tvsInside())

        threads.first().interrupt()
        threads.first().join(WAIT_MS)
        assertTrue("and one more once another has gone", door.enter("e", Kind.POLL) is TvDoor.Entry.In)
    }

    @Test
    fun `calls that were ended and will not go still count, so a TV cannot pile them up`() {
        val stuck = (1..TvDoor.MOST_CALLS).map { door.enter("a", Kind.OTHER) }
        Thread.interrupted()

        assertTrue(stuck.all { it is TvDoor.Entry.In })
        assertTrue(door.enter("a", Kind.OTHER) is TvDoor.Entry.Refused)

        stuck.forEach { (it as TvDoor.Entry.In).leave() }
        Thread.interrupted()
        assertEquals(emptySet<String>(), door.tvsInside())
    }

    @Test
    fun `cutting off one TV ends all of its calls and none of another's`() {
        val its = listOf(hang("a", Kind.POLL, "poll"), hang("a", Kind.STREAM, "stream"))
        hang("b", Kind.STREAM, "the other's")

        door.cutAll("a", "a test")
        its.forEach { it.join(WAIT_MS) }

        assertEquals(setOf("poll", "stream"), ended.toSet())
        assertEquals(setOf("b"), door.tvsInside())
    }

    private companion object {
        const val WAIT_MS = 5_000L
        const val FOREVER_MS = 60_000L
    }
}
