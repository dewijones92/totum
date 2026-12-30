package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.FakeRenderer
import com.dewijones92.totum.playback.cast.control.runSuspend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

class AnItemThatIsOverIsFollowedAgainTest {

    private var clock = 10_000L
    private val polls = PollsByHand()
    private val control = FakeCastControl(now = { clock })
    private val player = bridge(now = { clock }, scheduler = polls)

    private val state: Int get() = player.snapshot().playbackState

    private fun saysItIsAt(positionMs: Long, playing: Boolean = true) {
        control.currentReading = CastReading(positionMs, 120_000L, playing, clock, paused = !playing)
        polls.tick()
    }

    private fun playedToItsEnd() {
        player.attach(control)
        player.playsFromTheApp("film")
        saysItIsAt(119_000L)
        control.onEnded(false)
        assertEquals(Player.STATE_ENDED, state)
    }

    @Test
    fun `an item played again long after its end is followed again, to its next end`() {
        playedToItsEnd()
        player.setPlayWhenReady(false)
        clock += 35 * 60_000L

        player.seek(mediaItemIndex = 0, positionMs = 0L)
        player.setPlayWhenReady(true)
        clock += 1_000L
        saysItIsAt(1_000L)

        assertEquals(Player.STATE_READY, state)
        assertEquals(1_000L, player.positionNow())
        assertEquals("it is sent anew, once", listOf("film", "film"), control.loads)

        saysItIsAt(119_000L)
        control.onEnded(false)
        assertEquals(Player.STATE_ENDED, state)
    }

    @Test
    fun `paused on the device itself after it was played again, it is paused here too`() {
        playedToItsEnd()
        player.seek(mediaItemIndex = 0, positionMs = 0L)
        clock += 6_000L
        saysItIsAt(6_000L)

        repeat(2) {
            clock += 6_000L
            saysItIsAt(7_000L, playing = false)
        }

        assertFalse(player.snapshot().playWhenReady)
    }

    @Test
    fun `a jump back after the end goes on from there, and one while it is paused waits for play`() {
        playedToItsEnd()

        player.seek(mediaItemIndex = 0, positionMs = 60_000L)
        assertTrue(control.calls.last { it.startsWith("load:") }.endsWith("|60000"))

        saysItIsAt(119_000L)
        control.onEnded(false)
        player.setPlayWhenReady(false)
        player.seek(mediaItemIndex = 0, positionMs = 30_000L)
        assertEquals("nothing blinks up on the TV", 2, control.loads.size)
        assertEquals(Player.STATE_READY, state)
        assertEquals(30_000L, player.positionNow())

        player.setPlayWhenReady(true)
        assertTrue(control.calls.last { it.startsWith("load:") }.endsWith("|30000"))
        assertEquals(3, control.loads.size)
    }

    @Test
    fun `a jump in an item that still plays stays a plain jump`() {
        player.attach(control)
        player.playsFromTheApp("film")
        saysItIsAt(50_000L)

        player.seek(mediaItemIndex = 0, positionMs = 60_000L)

        assertTrue("seek:60000" in control.calls)
        assertEquals(listOf("film"), control.loads)
    }

    @Test
    fun `play alone does not wake a device whose item is over`() {
        playedToItsEnd()
        control.calls.clear()

        player.setPlayWhenReady(true)

        assertEquals(emptyList<String>(), control.calls)
        assertEquals(Player.STATE_ENDED, state)
    }

    @Test
    fun `an item that was over stays over when its device is lost, and one that was cut off does not`() {
        playedToItsEnd()
        control.onLost("switched off")
        assertEquals(Player.STATE_ENDED, state)

        player.attach(control)
        player.playsFromTheApp("film")
        saysItIsAt(60_000L)
        control.onLost("switched off")
        assertEquals(Player.STATE_IDLE, state)
    }

    @Test
    fun `whatever is asked for in whatever order, what the phone calls playing was sent and is followed`() {
        sequencesOf(Step.entries, length = 3).forEach { steps ->
            val run = Run()
            steps.forEachIndexed { at, step ->
                run.does(step)
                run.wrong()?.let { throw AssertionError("$it after ${steps.take(at + 1)}") }
            }
            run.player.detach()
            assertEquals("asked for ever after $steps", 0, run.polls.howMany)
        }
    }

    private fun sequencesOf(steps: List<Step>, length: Int): Sequence<List<Step>> =
        if (length == 0) {
            sequenceOf(emptyList())
        } else {
            sequencesOf(steps, length - 1).flatMap { before -> steps.asSequence().map { before + it } }
        }

    private enum class Step(val asks: Run.() -> Unit) {
        PLAY({ player.setPlayWhenReady(true) }),
        PAUSE({ player.setPlayWhenReady(false) }),
        START_AGAIN({ player.seek(player.snapshot().index, 0L) }),
        JUMP({ player.seek(player.snapshot().index, 30_000L) }),
        OTHER_ITEM({ player.seek(1 - player.snapshot().index, 0L) }),
        NEW_ITEMS({ newItems() }),
        PREPARE({ player.prepare() }),
        STOP({ player.stop() }),
        SEND_AGAIN({ player.sendAgain() }),
        FILE_GONE({ player.fileGone("film") }),
        HAND_OVER({
            player.whileAnotherFollows {
                newItems()
                player.prepare()
            }
        }),
        ENDS({
            connected?.hears(player, positionMs = 119_000L)
            connected?.onEnded?.invoke(false)
        }),
        FAILS({ connected?.onEnded?.invoke(true) }),
        IS_LOST({
            connected?.onLost?.invoke("gone")
            connected = null
        }),
        CONNECT({ connect(devices.first()) }),
        CONNECT_ANOTHER({ connect(devices.last()) }),
    }

    private class Run {
        val polls = PollsByHand()
        val player = bridge(scheduler = polls)
        val devices = listOf(FakeCastControl(), FakeCastControl())
        var connected: FakeCastControl? = devices.first()
        private var wasSent = true

        init {
            player.attach(devices.first())
            newItems()
            player.prepare()
            player.setPlayWhenReady(true)
        }

        fun newItems() = player.setMediaItems(listOf(FakeItem("film", "Film"), FakeItem("next", "Next")), 0, 0L)

        fun connect(device: FakeCastControl) {
            connected = device
            player.attach(device)
            player.prepare()
        }

        fun does(step: Step) {
            val sentBefore = devices.sumOf { it.loads.size }
            step.asks(this)
            when {
                devices.sumOf { it.loads.size } > sentBefore -> wasSent = true
                step in OVER_THERE -> wasSent = false
            }
        }

        fun wrong(): String? {
            if (connected == null) return "a lost device is asked".takeIf { polls.howMany > 0 }
            val plays = player.snapshot().playbackState == Player.STATE_BUFFERING
            return when {
                polls.howMany != (if (plays) 1 else 0) -> "plays=$plays and asked by ${polls.howMany}"
                plays && !wasSent -> "it is said to play and was not sent"
                else -> null
            }
        }
    }

    @Test
    fun `on a DLNA device an item plays, ends, plays again and ends again, and the queue goes on`() {
        FakeRenderer().use { tv ->
            val dlna = DlnaControl(tv.descriptionUrl, "TV", pollMs = POLL_MS)
            assertTrue(runSuspend { dlna.reachable() })
            tv.trackDuration = "0:02:00"
            val real = bridge(
                now = System::currentTimeMillis,
                io = Executors.newSingleThreadExecutor(),
                scheduler = Executors.newSingleThreadScheduledExecutor(),
                pollIntervalMs = POLL_MS,
            )
            try {
                real.attach(dlna)
                real.playsFromTheApp("film")
                tv.playsToItsEnd(real, sent = 1)

                real.setPlayWhenReady(false)
                real.seek(mediaItemIndex = 0, positionMs = 0L)
                real.setPlayWhenReady(true)
                tv.playsToItsEnd(real, sent = 2)

                real.setMediaItems(listOf(FakeItem("next", "Next")), startIndex = 0, startPositionMs = 0L)
                eventually("the next item is sent") { tv.count("SetAVTransportURI") == 3 }
                assertTrue(tv.last("SetAVTransportURI").args.getValue("CurrentURI").contains("/c/next/"))
            } finally {
                real.shutdown()
            }
        }
    }

    private fun FakeRenderer.playsToItsEnd(real: CastControlBridge<FakeItem>, sent: Int) {
        fun stateIs(wanted: Int) = real.snapshot().playbackState == wanted
        eventually("sent $sent time(s), and it plays from its start") {
            count("SetAVTransportURI") == sent && stateIs(Player.STATE_READY) && real.positionNow() < 20_000L
        }
        relTime = "0:00:30"
        eventually("it is at 30 s") { real.positionNow() in 30_000L..60_000L }
        relTime = "0:01:58"
        eventually("it is near its end") { real.positionNow() >= 118_000L }
        transportState = "STOPPED"
        eventually("its end is heard") { stateIs(Player.STATE_ENDED) }
        relTime = "0:00:00"
    }

    private fun eventually(what: String, isSo: () -> Boolean) {
        val until = System.nanoTime() + PATIENCE_NS
        while (!isSo()) {
            if (System.nanoTime() > until) throw AssertionError("never came: $what")
            Thread.sleep(POLL_MS)
        }
    }

    private companion object {
        const val POLL_MS = 20L
        const val PATIENCE_NS = 10_000_000_000L
        val OVER_THERE = setOf(Step.ENDS, Step.FAILS, Step.STOP)
    }
}
