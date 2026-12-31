package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.ScreenListeners
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class FarTvControlTest {

    private var now = 1_000_000L
    private val file = Files.createTempDirectory("far-tvs").resolve("far-tvs.json").toFile()
    private val tvs = FarTvs(file, { now }, pollWaitMs = 0)
    private val control = FarTvControl("tv-a", tvs)
    private val ended = mutableListOf<Boolean>()
    private val lost = mutableListOf<String>()

    init {
        control.onEnded = { ended += it }
        control.onLost = { lost += it }
        say("hello", "name=Kitchen&tab=first")
        control.load("http://pi:8771/c/0123456789abcdef/manifest.mpd", "application/dash+xml", "A", 0, picture = false)
    }

    private fun say(call: String, what: String): String =
        String((tvs.link.replyToGuest("tv-a", call, what, "tv-a") as HttpReply.Bytes).body)

    private fun reports(atMs: Long, more: String = "playing=1") = say("state", "load=1&pos=$atMs&$more")

    private fun silentFor(ms: Long) {
        now += ms
        tvs.sweep()
    }

    private fun place() = control.reading()?.positionAt(now)

    @Test
    fun `it is told a path and no address of the home network, and may fetch just that`() {
        val told = say("poll", "after=0")

        assertTrue(told, "\"url\":\"/c/0123456789abcdef/manifest.mpd\"" in told)
        assertFalse(told, "pi:8771" in told)
        assertTrue(tvs.isGiven("tv-a", "0123456789abcdef"))
    }

    @Test
    fun `a line that drops for four minutes is no pause, no end and no loss, and the place goes on as a guess`() {
        reports(atMs = 60_000)
        silentFor(FarTvControl.OLD_AFTER_MS)
        assertFalse(control.outOfTouch)
        assertEquals(true, control.reading()?.playsNow)

        silentFor(225_000)
        assertTrue(control.outOfTouch)
        assertNull("whether it plays is not known", control.reading()?.playsNow)
        assertEquals(60_000 + FarTvControl.OLD_AFTER_MS + 225_000, place())
        assertEquals(emptyList<String>(), lost)

        reports(atMs = 299_000)
        assertFalse(control.outOfTouch)
        assertEquals(299_000L, place())
        assertEquals(emptyList<Boolean>(), ended)
    }

    @Test
    fun `an end that came while the line was down is told when it is back`() {
        reports(atMs = 60_000)
        silentFor(60_000)

        reports(atMs = 90_000, more = "ended=1")

        assertEquals(listOf(false), ended)
    }

    @Test
    fun `after five minutes it is lost, with the place where it was last heard`() {
        reports(atMs = 60_000)
        var placeWhenLost: Long? = null
        control.onLost = {
            lost += it
            placeWhenLost = place()
        }

        silentFor(FarTvs.GONE_AFTER_MS)

        assertEquals(listOf("the TV has not been heard from for 5 minutes"), lost)
        assertEquals(60_000L, placeWhenLost)
        assertFalse("that place was heard, and is no guess", control.outOfTouch)
        assertFalse(runBlocking { control.reachable() })
    }

    @Test
    fun `leaving on the TV is heard at once and once, though the TV is back a moment later`() {
        reports(atMs = 60_000)

        say("bye", "")
        assertEquals(listOf("Totum TV was closed on the TV"), lost)

        silentFor(ScreenListeners.SWEEP_MS)
        say("hello", "name=Kitchen")
        silentFor(ScreenListeners.SWEEP_MS)
        assertEquals(listOf("Totum TV was closed on the TV"), lost)
        assertTrue("ready for the next play", runBlocking { control.reachable() })
    }

    @Test
    fun `a TV that starts anew in the middle of a song is told at once and once, at the place it was last heard`() {
        reports(atMs = 60_000, more = "playing=1&tab=first")
        silentFor(60_000)
        var placeWhenLost: Long? = null
        control.onLost = {
            lost += it
            placeWhenLost = place()
        }

        say("hello", "name=Kitchen&tab=second")
        repeat(3) { silentFor(ScreenListeners.SWEEP_MS) }

        assertEquals(1, lost.size)
        assertEquals(60_000L, placeWhenLost)
        assertTrue("ready for the next play", runBlocking { control.reachable() })
    }

    @Test
    fun `a TV whose network dropped for a moment says hello again, and nothing is stopped for that`() {
        reports(atMs = 60_000, more = "playing=1&tab=first")
        silentFor(30_000)

        say("hello", "name=Kitchen&tab=first")
        reports(atMs = 90_000, more = "playing=1&tab=first")
        silentFor(ScreenListeners.SWEEP_MS)

        assertEquals(emptyList<String>(), lost)
        assertEquals(emptyList<Boolean>(), ended)
        assertEquals(true, control.reading()?.playsNow)
        assertEquals(91_000L, place())
    }

    @Test
    fun `a TV that leaves and stays away is told of once`() {
        reports(atMs = 60_000)

        say("bye", "")
        repeat(5) { silentFor(ScreenListeners.SWEEP_MS) }

        assertEquals(listOf("Totum TV was closed on the TV"), lost)
    }

    @Test
    fun `what is paused stays paused however long the TV is silent`() {
        reports(atMs = 60_000, more = "playing=0")

        silentFor(200_000)

        assertEquals(false, control.reading()?.playsNow)
        assertEquals(60_000L, place())
    }

    @Test
    fun `what it cannot fetch is not sent to it, so it learns no other address`() {
        val before = say("poll", "after=0")
        val addresses = listOf("https://feeds.example/private/a.m3u8?key=k", "http://pi:8771/y/abc.webm")

        addresses.forEach { address ->
            val refusal = runCatching { control.load(address, "audio/mpeg", "B", 0, picture = false) }.exceptionOrNull()
            assertEquals(FarTvControl.NOT_FROM_THE_PI, refusal?.message)
        }

        assertEquals(before, say("poll", "after=0"))
    }

    @Test
    fun `it takes the sound only, and says why`() {
        assertFalse(control.showsPictures)
        assertFalse(control.showsStills)
        assertTrue(control.whySoundOnly.startsWith("📶"))
    }
}
