package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The page that plays, closed, silent or fetched again, with no Android: where the item is then, and who is told. */
class APageThatGoesAwayTest {
    private var now = 1_000_000L
    private val link = ScreenLink("k3y", { ByteArray(0) }, { now }, pollWaitMs = 0)
    private val place = PagePlace({ now }, goodbyeAtMs = { link.screen(PAGE)?.byeAtMs?.takeIf { it != 0L } })
    private val gone = mutableListOf<String>()
    private val waiting = mutableListOf<Pair<Long, () -> Unit>>()
    private val watch =
        PageWatch(link, { now }, later = { ms, look -> waiting += now + ms to look }, onGone = gone::add)
    private val reached get() = place.reachedMs(speed = 1f, lengthMs = LENGTH_MS)

    init {
        link.onReport = { id, report -> if (id == PAGE) place.heard(report) }
        link.onBye = { id, atMs -> if (id == PAGE) place.saidGoodbye(atMs) }
    }

    private fun ask(call: String, id: String = PAGE, more: String = "") =
        link.replyTo(HttpRequest("GET", "/screen/$call?key=k3y&id=$id&tab=a$more", emptyMap(), "192.168.0.20"))

    private fun says(positionMs: Long, playing: Boolean = true, id: String = PAGE) =
        ask("state", id, "&pos=$positionMs&playing=${if (playing) 1 else 0}&load=1")

    private fun passes(ms: Long) {
        val until = now + ms
        while (true) {
            val next = waiting.minByOrNull { it.first }?.takeIf { it.first <= until } ?: break
            waiting -= next
            now = maxOf(now, next.first)
            next.second()
        }
        now = until
    }

    private fun plays(from: Long = PLACE_MS) {
        ask("hello", more = "&name=A%20page")
        place.askFor(from)
        watch.begin(PAGE) {}
        says(from)
    }

    private fun waitsAt(): Long {
        place.staysWhereItWasHeard(speed = 1f, lengthMs = LENGTH_MS)
        return reached
    }

    @Test
    fun `a page that is closed is gone after its grace, and the item stays where it was at the goodbye`() {
        plays()
        passes(400)
        ask("bye")

        passes(PageWatch.RELOADS_WITHIN_MS - 500)
        assertEquals("it may only be reloading", emptyList<String>(), gone)
        passes(2_000)

        assertEquals(listOf("its page was closed"), gone)
        assertEquals(PLACE_MS + 400, waitsAt())
        passes(60 * 60_000)
        assertEquals("an hour later", PLACE_MS + 400, reached)
        assertEquals("told once", 1, gone.size)
    }

    @Test
    fun `a reload within the grace stops nothing, and goes on where the page was left`() {
        plays()
        ask("bye")
        passes(3_000)
        ask("hello", more = "&name=A%20page")
        passes(2_000)

        assertEquals("nothing was heard while it was away", PLACE_MS, reached)
        assertTrue("it is not playing until it says so", place.isUnheard)
        says(PLACE_MS)
        assertFalse(place.isUnheard)
        repeat(30) {
            passes(1_000)
            says(PLACE_MS + it * 1_000)
        }

        assertEquals(emptyList<String>(), gone)
    }

    @Test
    fun `a report that was on its way at the goodbye does not take the goodbye back`() {
        plays()
        ask("bye")
        passes(100)
        says(PLACE_MS)
        passes(2_000)
        ask("hello", more = "&name=A%20page")
        passes(2_000)

        assertTrue("the page has not loaded it again", place.isUnheard)
        assertEquals("nothing was heard while it was away", PLACE_MS, reached)
    }

    @Test
    fun `a silent page counts on for seconds only, and the item stays at its last report`() {
        plays()
        passes(PagePlace.COUNTS_ON_MS)
        assertFalse(place.isUnheard)
        passes(20_000)

        assertTrue("nothing counts as played any more", place.isUnheard)
        assertEquals(PLACE_MS + PagePlace.COUNTS_ON_MS, reached)
        assertEquals(emptyList<String>(), gone)
        passes(10_000)

        assertEquals(listOf("its page stopped answering"), gone)
        assertEquals(PLACE_MS, waitsAt())
    }

    /** What a browser leaves of a page in the background: its timers run once a minute, its waiting call goes on. */
    @Test
    fun `a page in the background that only keeps its call open is not gone`() {
        plays()
        repeat(9) {
            ask("poll", more = "&after=0")
            passes(20_000)
        }
        assertEquals(emptyList<String>(), gone)

        says(PLACE_MS + 180_000)
        assertEquals(PLACE_MS + 180_000, reached)
        assertFalse(place.isUnheard)
    }

    @Test
    fun `a page that comes back after it was given up is heard again, and starts nothing`() {
        plays()
        ask("bye")
        passes(10_000)
        val kept = waitsAt()
        ask("hello", more = "&name=A%20page")
        passes(60_000)

        assertEquals(1, gone.size)
        assertEquals(kept, reached)
        assertTrue(link.heardWithin(PAGE, 61_000))
    }

    @Test
    fun `a page closed right after a jump leaves the item where the person jumped to`() {
        plays()
        place.askFor(90_000)
        ask("bye")
        passes(10_000)

        assertEquals(1, gone.size)
        assertEquals(90_000L, waitsAt())
    }

    @Test
    fun `a report from before the jump does not undo it`() {
        plays()
        val old = place.latest!!
        passes(10)
        place.askFor(90_000)

        place.heard(old)

        assertEquals(90_000L, reached)
    }

    @Test
    fun `a page closed while it is paused does not move the item`() {
        plays()
        says(PLACE_MS + 700, playing = false)
        passes(900)
        ask("bye")
        passes(10_000)

        assertEquals(1, gone.size)
        assertEquals(PLACE_MS + 700, waitsAt())
    }

    @Test
    fun `an item that was near its end does not run past it`() {
        plays(from = LENGTH_MS - 2_000)
        passes(4_000)

        assertEquals(LENGTH_MS, reached)
        passes(60_000)
        assertEquals("only what was heard", LENGTH_MS - 2_000, waitsAt())
    }

    @Test
    fun `a length that is too short does not pull the page back`() {
        plays(from = LENGTH_MS + 5_000)
        passes(1_000)

        assertEquals(LENGTH_MS + 5_000, reached)
    }

    @Test
    fun `a page that only shows the queue can be closed`() {
        plays()
        ask("hello", id = "other", more = "&name=Another")
        ask("bye", id = "other")
        repeat(40) {
            passes(1_000)
            says(PLACE_MS + it * 1_000)
        }

        assertEquals(emptyList<String>(), gone)
        assertFalse(place.isUnheard)
    }

    @Test
    fun `a page that is left for a TV and closed after that is not missed`() {
        plays()
        watch.end()
        ask("bye")
        passes(60_000)

        assertEquals(emptyList<String>(), gone)
    }

    @Test
    fun `of two pages the one that plays now is watched`() {
        plays()
        ask("hello", id = "other", more = "&name=Another")
        watch.begin("other") {}
        ask("bye")
        passes(10_000)
        assertEquals(emptyList<String>(), gone)

        ask("bye", id = "other")
        passes(10_000)
        assertEquals(listOf("its page was closed"), gone)
    }

    @Test
    fun `a report that was on its way when the page was closed does not start it again`() {
        plays()
        ask("bye")
        passes(100)
        says(PLACE_MS + 50)
        passes(4_000)

        assertTrue(place.isUnheard)
        assertEquals(PLACE_MS + 50, reached)
    }

    private companion object {
        const val PAGE = "pc1"
        const val PLACE_MS = 60_000L
        const val LENGTH_MS = 600_000L
    }
}
