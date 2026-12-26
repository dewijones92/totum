package com.dewijones92.totum.playback.cast.contract

import com.dewijones92.totum.playback.cast.control.CastControl
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

@Suppress("TooManyFunctions")
public abstract class CastControlContract {

    public abstract val covers: Class<out CastControl>

    protected abstract fun newBench(): CastBench

    protected open val gaps: Map<CastPromise, String> get() = emptyMap()

    @Test
    public fun `an item starts at the place it was left`(): Unit = promise(CastPromise.STARTS_AT_ITS_PLACE) {
        connect()
        load(startAtMs = LATER_MS)

        eventually("plays from its place") { bench.playing && bench.placeMs == LATER_MS && placeRead() == LATER_MS }
    }

    @Test
    public fun `what is paused stays paused until play is pressed`(): Unit = promise(CastPromise.PAUSED_STAYS_PAUSED) {
        playsAt(EARLY_MS)

        control.pause(true)
        eventually("is paused") { !bench.playing && playsNow() == false }
        lookOn()
        assertFalse("it stayed paused", bench.playing)
        assertEquals(false, playsNow())
        assertNothingIsOver()

        control.pause(false)
        eventually("plays again") { bench.playing && playsNow() == true }
    }

    @Test
    public fun `a pause by the TV's own remote is told once`(): Unit = promise(CastPromise.FOLLOWS_THE_TVS_OWN_REMOTE) {
        playsAt(EARLY_MS)
        eventually("the start is told") { told.isNotEmpty() }
        assertEquals(listOf(true), told.toList())

        bench.pausedByItsOwnRemote()
        eventually("the pause is told") { told.size > 1 }
        lookOn()

        assertEquals(listOf(true, false), told.toList())
        assertNothingIsOver()
    }

    @Test
    public fun `a seek moves the TV and the place shown`(): Unit = promise(CastPromise.SEEKS) {
        playsAt(EARLY_MS)

        control.seek(LATER_MS)

        eventually("is at the new place") { bench.placeMs == LATER_MS && placeRead() == LATER_MS }
        lookOn()
        assertEquals("and stays there", LATER_MS, placeRead())
        assertNothingIsOver()
    }

    @Test
    public fun `an item that finished has ended once and did not fail`(): Unit =
        promise(CastPromise.A_REAL_END_IS_AN_END) {
            playsAt(EARLY_MS)

            bench.finishes()
            eventually("the end is told") { ended.isNotEmpty() }
            lookOn()

            assertEquals("ended once, and not as a failure", listOf(false), ended.toList())
            assertEquals(emptyList<String>(), lost.toList())
        }

    @Test
    public fun `an item the TV would not play is never told as finished`(): Unit =
        promise(CastPromise.A_FAILURE_IS_NO_END) {
            connect()
            bench.refusesWhatComes()

            load()
            lookOn()

            assertFalse("told as finished: $ended", false in ended)
        }

    @Test
    public fun `an item the TV would not play is told as failed`(): Unit = promise(CastPromise.A_FAILURE_IS_TOLD) {
        connect()
        bench.refusesWhatComes()

        load()
        eventually("the failure is told") { ended.isNotEmpty() }
        lookOn()

        assertEquals(listOf(true), ended.toList())
    }

    @Test
    public fun `a TV that goes away is told as lost once and keeps the place`(): Unit =
        promise(CastPromise.A_LOST_DEVICE_SAYS_SO_AND_KEEPS_THE_PLACE) {
            playsAt(EARLY_MS)

            isLost()

            assertNotEquals("the reason is in words", "", lost.single().trim())
            assertEquals("a loss is not the end of the item", emptyList<Boolean>(), ended.toList())
            assertEquals(EARLY_MS, placeRead())
            assertFalse("and it does not say it is there", reachable())
        }

    @Test
    public fun `a TV that was lost plays again when it is chosen again`(): Unit =
        promise(CastPromise.PLAYS_AGAIN_AFTER_IT_WAS_LOST) {
            playsAt(EARLY_MS)
            isLost()

            bench.comesBack()
            connect()
            load(startAtMs = LATER_MS)

            eventually("plays from its place") { bench.playing && bench.placeMs == LATER_MS && playsNow() == true }
        }

    @Test
    public fun `letting go is no end and no loss, and the TV plays again when it is chosen again`(): Unit =
        promise(CastPromise.PLAYS_AGAIN_AFTER_IT_WAS_LET_GO) {
            playsAt(EARLY_MS)

            control.stop()
            control.release()
            eventually("the TV has stopped") { !bench.playing }
            lookOn()
            assertNothingIsOver()

            connect()
            load(startAtMs = LATER_MS)
            eventually("plays from its place") { bench.playing && bench.placeMs == LATER_MS && playsNow() == true }
        }

    @Test
    public fun `the volume is set, or it is said that it cannot be`(): Unit =
        promise(CastPromise.VOLUME_OR_AN_HONEST_REFUSAL) {
            playsAt(EARLY_MS)
            val before = bench.volume
            val refusal = control.volumeRefusal()

            control.volume(QUIET)

            if (refusal == null) {
                eventually("is quieter") { bench.volume == QUIET && control.volumePercent() == QUIET }
            } else {
                lookOn()
                assertNotEquals("the refusal is in words", "", refusal.trim())
                assertEquals(before, bench.volume)
                assertNull("no level is shown that nobody can set", control.volumePercent())
            }
        }

    @Test
    public fun `a film is called a film and a song is not`(): Unit = promise(CastPromise.A_FILM_IS_CALLED_A_FILM) {
        connect()
        assertTrue("a TV with a screen shows pictures", control.showsPictures)

        load(picture = true)
        eventually("the film plays") { bench.playing }
        bench.saidToBeAFilm?.let { assertTrue("the film was called something else", it) }

        load(picture = false)
        eventually("the song plays") { bench.playing }
        bench.saidToBeAFilm?.let { assertFalse("the song was called a film", it) }
    }

    private fun promise(which: CastPromise, check: Case.() -> Unit) {
        val broken = runCatching { newBench().use { Case(it).check() } }.exceptionOrNull()
        val gap = gaps[which]
        when {
            gap == null -> broken?.let { throw it }
            broken == null -> fail("$which is kept now, so take it out of the gaps (it said: $gap)")
        }
    }

    private class Case(val bench: CastBench) {
        val control: CastControl = bench.control
        val ended = CopyOnWriteArrayList<Boolean>()
        val lost = CopyOnWriteArrayList<String>()
        val told = CopyOnWriteArrayList<Boolean>()

        init {
            control.onEnded = { ended += it }
            control.onLost = { lost += it }
            control.onPlaysNow = { told += it }
        }

        fun reachable(): Boolean = runBlocking { control.reachable() }

        fun connect() = assertTrue("the device is there", reachable())

        fun load(startAtMs: Long = 0, picture: Boolean = false) =
            control.load("http://127.0.0.1:9/c/ab/item", "application/x-mpegURL", "Item", startAtMs, picture)

        fun placeRead(): Long? = control.reading()?.positionMs

        fun playsNow(): Boolean? = control.reading()?.playsNow

        fun playsAt(positionMs: Long) {
            connect()
            load()
            eventually("the item plays") { bench.playing }
            bench.playsAt(positionMs)
            eventually("is heard at its place") { playsNow() == true && placeRead() == positionMs }
        }

        fun isLost() {
            bench.goesAway()
            eventually("the loss is told") { lost.isNotEmpty() }
            lookOn()
            assertEquals("told once", 1, lost.size)
        }

        fun assertNothingIsOver() {
            assertEquals("nothing has ended", emptyList<Boolean>(), ended.toList())
            assertEquals("nothing is lost", emptyList<String>(), lost.toList())
        }

        fun lookOn() = repeat(LOOKS) {
            bench.look()
            Thread.sleep(BETWEEN_LOOKS_MS)
        }

        fun eventually(what: String, holds: () -> Boolean) {
            val deadline = System.nanoTime() + PATIENCE_NS
            while (!holds()) {
                if (System.nanoTime() > deadline) {
                    fail(
                        "never: $what. The TV: playing=${bench.playing} at ${bench.placeMs}ms, " +
                            "volume ${bench.volume}; heard: playsNow=${playsNow()} at ${placeRead()}ms, " +
                            "ended=$ended, lost=$lost, told=$told",
                    )
                }
                bench.look()
                Thread.sleep(BETWEEN_LOOKS_MS)
            }
        }
    }

    private companion object {
        const val EARLY_MS = 5_000L
        const val LATER_MS = 125_000L
        const val QUIET = 20
        const val LOOKS = 5
        const val BETWEEN_LOOKS_MS = 10L
        const val PATIENCE_NS = 5_000_000_000L
    }
}
