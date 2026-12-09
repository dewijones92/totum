package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.PictureStallJudge.Kind
import com.dewijones92.totum.playback.cast.PictureStallJudge.Sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureStallJudgeTest {

    private val judge = PictureStallJudge()

    private fun phone(
        at: Long,
        rendered: Int,
        dropped: Int,
        playing: Boolean = true,
        buffering: Boolean = false,
        hasVideo: Boolean = true,
        shown: Boolean = true,
        skipped: Int? = null,
        ahead: Long? = null,
    ) = Sample(
        atMs = at,
        playing = playing,
        buffering = buffering,
        positionMs = at,
        hasVideo = hasVideo,
        shown = shown,
        rendered = rendered,
        droppedLate = dropped,
        skipped = skipped,
        aheadMs = ahead,
    )

    private fun drawing(
        seconds: Int,
        renderedPerSample: Int,
        droppedPerSample: Int,
        skippedPerSample: Int = 0,
        from: Long = 0,
        startRendered: Int = 1_000,
        startDropped: Int = 0,
        startSkipped: Int = 0,
        judged: PictureStallJudge = judge,
    ): List<PictureStallJudge.Verdict> {
        val samples = seconds / 2
        return (0..samples).map { i ->
            judged.judge(
                phone(
                    at = from + i * 2_000L,
                    rendered = startRendered + i * renderedPerSample,
                    dropped = startDropped + i * droppedPerSample,
                    skipped = startSkipped + i * skippedPerSample,
                ),
            )
        }
    }

    private fun pi(at: Long, position: Long?, playing: Boolean = true, buffering: Boolean = false) =
        Sample(atMs = at, playing = playing, buffering = buffering, positionMs = position)

    private fun starved(
        from: Long,
        to: Long,
        startRendered: Int = 100,
        startDropped: Int = 0,
    ): PictureStallJudge.Verdict {
        var last: PictureStallJudge.Verdict? = null
        var at = from
        while (at <= to) {
            last = judge.judge(phone(at, startRendered, startDropped + ((at - from) / 20).toInt()))
            at += 2_000
        }
        return last!!
    }

    @Test
    fun `the phone steps down after ten seconds of no rendered frames while the decoder drops them`() {
        val before = starved(from = 0, to = 8_000)
        val after = judge.judge(phone(10_000, rendered = 100, dropped = 500))

        assertEquals(Kind.WAITING, before.kind)
        assertEquals(Kind.STEP_DOWN, after.kind)
        assertTrue(after.stepDown)
        assertEquals(10_000L, after.idleMs)
    }

    @Test
    fun `any rendered frame in the window starts the count again`() {
        (0L..8_000L step 2_000L).forEach { judge.judge(phone(it, rendered = 100, dropped = (it / 2_000).toInt())) }

        val moved = judge.judge(phone(10_000, rendered = 101, dropped = 5))
        val later = judge.judge(phone(18_000, rendered = 101, dropped = 9))

        assertEquals(Kind.MOVING, moved.kind)
        assertEquals(Kind.WAITING, later.kind)
        assertEquals(8_000L, later.idleMs)
    }

    @Test
    fun `a renderer counter that went backwards is a new decoder and counts as a picture`() {
        starved(from = 0, to = 8_000, startRendered = 5_000)

        val verdict = judge.judge(phone(10_000, rendered = 3, dropped = 500))

        assertEquals(Kind.MOVING, verdict.kind)
    }

    @Test
    fun `no frames and none dropped either is nothing to draw, not a decoder falling behind, so it does not step`() {
        var verdict = judge.judge(phone(0, rendered = 100, dropped = 7))
        var at = 2_000L
        while (at <= 30_000) {
            verdict = judge.judge(phone(at, rendered = 100, dropped = 7))
            at += 2_000
        }

        assertEquals(Kind.NOTHING_TO_DRAW, verdict.kind)
        assertFalse(verdict.stepDown)
    }

    @Test
    fun `it never fires while buffering, paused, not watched or with no video, however long`() {
        val cases = mapOf(
            Kind.BUFFERING to { at: Long -> phone(at, 100, (at / 20).toInt(), playing = false, buffering = true) },
            Kind.NOT_PLAYING to { at: Long -> phone(at, 100, (at / 20).toInt(), playing = false) },
            Kind.NOT_WATCHING to { at: Long -> phone(at, 100, (at / 20).toInt(), shown = false) },
        )
        cases.forEach { (kind, sample) ->
            val j = PictureStallJudge()
            var verdict = j.judge(sample(0))
            var at = 2_000L
            while (at <= 60_000) {
                verdict = j.judge(sample(at))
                at += 2_000
            }
            assertEquals(kind.name, kind, verdict.kind)
        }
        val noVideo = PictureStallJudge()
        var last = noVideo.judge(phone(0, 100, 0, hasVideo = false))
        var at = 2_000L
        while (at <= 60_000) {
            last = noVideo.judge(phone(at, 100, (at / 20).toInt(), hasVideo = false))
            at += 2_000
        }
        assertEquals(Kind.NOT_WATCHING, last.kind)
    }

    @Test
    fun `a pause in the middle of a freeze starts the ten seconds again`() {
        starved(from = 0, to = 8_000)
        judge.judge(phone(10_000, 100, 500, playing = false))

        val resumed = judge.judge(phone(12_000, 100, 520))
        val soon = judge.judge(phone(20_000, 100, 700))
        val due = judge.judge(phone(22_000, 100, 760))

        assertEquals(Kind.WAITING, resumed.kind)
        assertEquals(Kind.WAITING, soon.kind)
        assertEquals(Kind.STEP_DOWN, due.kind)
    }

    @Test
    fun `one step per window, then it waits another full window before judging again`() {
        starved(from = 0, to = 10_000)
        judge.handled(stepped = true)

        val next = judge.judge(phone(12_000, rendered = 0, dropped = 600))
        val stillWaiting = judge.judge(phone(20_000, rendered = 0, dropped = 900))
        val due = judge.judge(phone(22_000, rendered = 0, dropped = 950))

        assertEquals(Kind.WAITING, next.kind)
        assertEquals(Kind.WAITING, stillWaiting.kind)
        assertEquals(Kind.STEP_DOWN, due.kind)
    }

    @Test
    fun `after saying there is nothing lower it stays quiet until the picture moves`() {
        starved(from = 0, to = 10_000)
        judge.handled(stepped = false)

        val quiet = judge.judge(phone(40_000, rendered = 100, dropped = 4_000))
        val moved = judge.judge(phone(42_000, rendered = 140, dropped = 4_000))

        assertEquals(Kind.GAVE_UP, quiet.kind)
        assertFalse(quiet.stepDown)
        assertEquals(Kind.MOVING, moved.kind)
    }

    @Test
    fun `a new item starts a fresh count`() {
        starved(from = 0, to = 8_000)
        judge.reset()

        val verdict = judge.judge(phone(10_000, rendered = 100, dropped = 500))

        assertEquals(Kind.WAITING, verdict.kind)
        assertEquals(0L, verdict.idleMs)
    }

    @Test
    fun `a picture that still draws steps down when the decoder drops 90 percent of its frames for ten seconds`() {
        val verdicts = drawing(seconds = 10, renderedPerSample = 12, droppedPerSample = 108)

        assertTrue("no step before the window is up", verdicts.dropLast(1).none { it.stepDown })
        val step = verdicts.last()
        assertEquals(Kind.STEP_DOWN, step.kind)
        assertEquals(10_000L, step.idleMs)
        assertEquals(0.9, step.dropRatio!!, 0.001)
        assertTrue(step.why, step.why.contains("90%"))
    }

    @Test
    fun `80 percent dropped for as long as it likes does not step down`() {
        val verdicts = drawing(seconds = 60, renderedPerSample = 24, droppedPerSample = 96)

        assertTrue(verdicts.none { it.stepDown })
        assertEquals(Kind.MOVING, verdicts.last().kind)
        assertEquals(0.8, verdicts[5].dropRatio!!, 0.001)
    }

    @Test
    fun `exactly 85 percent dropped does not step, only more than that does`() {
        val exactly = drawing(seconds = 20, renderedPerSample = 18, droppedPerSample = 102)
        val more = drawing(
            seconds = 10,
            renderedPerSample = 17,
            droppedPerSample = 103,
            judged = PictureStallJudge(),
        )

        assertTrue(exactly.none { it.stepDown })
        assertTrue(more.last().stepDown)
    }

    @Test
    fun `a brief burst of drops inside a healthy picture does not step down`() {
        listOf(1, 2).forEach { burstSamples ->
            val j = PictureStallJudge()
            var rendered = 1_000
            var dropped = 0
            val verdicts = (0..15).map { i ->
                val burst = i in 2 until 2 + burstSamples
                rendered += if (burst) 12 else 120
                dropped += if (burst) 108 else 0
                j.judge(phone(i * 2_000L, rendered, dropped))
            }

            assertTrue("burst of $burstSamples sample(s)", verdicts.none { it.stepDown })
        }
    }

    @Test
    fun `buffering pauses the window clock instead of restarting it`() {
        var rendered = 1_000
        var dropped = 0
        val verdicts = (0..9).map { i ->
            val buffering = i == 3
            rendered += 12
            dropped += 108
            judge.judge(phone(i * 2_000L, rendered, dropped, playing = !buffering, buffering = buffering))
        }

        assertEquals(Kind.BUFFERING, verdicts[3].kind)
        assertTrue("two seconds of buffering do not count", verdicts.subList(0, 6).none { it.stepDown })
        assertEquals("ten seconds of playing time, not of wall time", Kind.STEP_DOWN, verdicts[6].kind)
    }

    private inner class Run(private val judged: PictureStallJudge = judge, private val stepMs: Long = 1_000) {
        var at = 0L
        var rendered = 1_000
        var dropped = 0
        private var burstOnResume = 0
        val verdicts = mutableListOf<Pair<Long, PictureStallJudge.Verdict>>()

        val firstStepAtMs: Long? get() = verdicts.firstOrNull { it.second.stepDown }?.first

        fun play(seconds: Int, renderedPerSecond: Int = 7, droppedPerSecond: Int = 93) {
            repeat((seconds * 1_000 / stepMs).toInt()) {
                at += stepMs
                rendered += (renderedPerSecond * stepMs / 1_000).toInt()
                dropped += (droppedPerSecond * stepMs / 1_000).toInt() + burstOnResume
                burstOnResume = 0
                verdicts += at to judged.judge(phone(at, rendered, dropped))
            }
        }

        fun buffer(seconds: Int, burstAfter: Int = 0) {
            repeat((seconds * 1_000 / stepMs).toInt()) {
                at += stepMs
                verdicts += at to judged.judge(phone(at, rendered, dropped, playing = false, buffering = true))
            }
            burstOnResume = burstAfter
        }

        fun blips(
            seconds: Int,
            playingSeconds: Int,
            bufferingSeconds: Int,
            renderedPerSecond: Int,
            droppedPerSecond: Int,
        ) {
            var left = seconds
            while (left > 0) {
                play(playingSeconds, renderedPerSecond, droppedPerSecond)
                buffer(bufferingSeconds)
                left -= playingSeconds + bufferingSeconds
            }
        }
    }

    @Test
    fun `a 93 percent slideshow that goes into brief buffering every few seconds still steps down once`() {
        val run = Run()
        run.blips(seconds = 30, playingSeconds = 6, bufferingSeconds = 1, renderedPerSecond = 7, droppedPerSecond = 93)

        val first = run.firstStepAtMs
        assertTrue("it never stepped: ${run.verdicts.map { it.second.kind }}", first != null)
        assertTrue("first step at $first ms", first!! in 10_000L..13_000L)
        assertTrue(run.verdicts.takeWhile { it.first < first }.none { it.second.stepDown })
    }

    @Test
    fun `the same slideshow sampled every two seconds with a buffering blip every fourth sample steps down`() {
        val run = Run(judged = PictureStallJudge(), stepMs = 2_000)
        run.blips(seconds = 32, playingSeconds = 6, bufferingSeconds = 2, renderedPerSecond = 7, droppedPerSecond = 93)

        val first = run.firstStepAtMs
        assertTrue("it never stepped: ${run.verdicts.map { it.second.kind }}", first != null)
        assertEquals(14_000L, first)
    }

    @Test
    fun `a 70 percent slideshow with brief buffering never steps, however many frames the catch-up drops`() {
        val run = Run()
        repeat(8) {
            run.play(seconds = 6, renderedPerSecond = 30, droppedPerSecond = 70)
            run.buffer(seconds = 1, burstAfter = 1_500)
        }

        assertTrue(run.verdicts.map { it.second.kind }.toString(), run.verdicts.none { it.second.stepDown })
    }

    @Test
    fun `no frames at all with brief buffering blips still steps down on the no-frames rule`() {
        val run = Run()
        run.blips(seconds = 30, playingSeconds = 6, bufferingSeconds = 1, renderedPerSecond = 0, droppedPerSecond = 1)

        val first = run.firstStepAtMs
        assertTrue("it never stepped: ${run.verdicts.map { it.second.kind }}", first != null)
        assertTrue("first step at $first ms", first!! in 10_000L..13_000L)
        val why = run.verdicts.first { it.second.stepDown }.second.why
        assertTrue(why, why.contains("no frame drawn"))
    }

    @Test
    fun `a buffering of twelve seconds is under the cap, so the window picks up where it stopped`() {
        val run = Run()
        run.play(seconds = 5)
        run.buffer(seconds = 12)
        run.play(seconds = 12)

        assertEquals(23_000L, run.firstStepAtMs)
    }

    @Test
    fun `a buffering longer than fifteen seconds throws the window away and the count starts again`() {
        val run = Run()
        run.play(seconds = 5)
        run.buffer(seconds = 17)
        run.play(seconds = 12)

        assertEquals(33_000L, run.firstStepAtMs)
        val notes = run.verdicts.mapNotNull { it.second.windowNote }
        assertTrue(notes.toString(), notes.any { it.startsWith("window paused") })
        val cap = "window reset: buffering for 16000ms, over the 15000ms cap"
        assertTrue(notes.toString(), notes.any { it.startsWith(cap) })
    }

    @Test
    fun `a buffering of exactly fifteen seconds is still a pause, one more second is a reset`() {
        val exactly = Run()
        exactly.play(seconds = 5)
        exactly.buffer(seconds = 15)
        exactly.play(seconds = 12)
        val over = Run(judged = PictureStallJudge())
        over.play(seconds = 5)
        over.buffer(seconds = 16)
        over.play(seconds = 12)

        assertEquals(26_000L, exactly.firstStepAtMs)
        assertEquals(32_000L, over.firstStepAtMs)
    }

    @Test
    fun `a pause and a resume each say so once, with the time paused and what was ignored`() {
        val run = Run()
        run.play(seconds = 4)
        run.buffer(seconds = 3, burstAfter = 250)
        run.play(seconds = 2)

        val notes = run.verdicts.mapNotNull { it.second.windowNote }
        assertEquals(notes.toString(), 2, notes.size)
        assertTrue(notes[0], notes[0].startsWith("window paused: buffering began after 4000ms of the 10000ms window"))
        val resumed = "window resumed after 3000ms of buffering, 3000ms paused in this window"
        assertTrue(notes[1], notes[1].startsWith(resumed))
        assertTrue(notes[1], notes[1].contains("droppedLate=343"))
    }

    @Test
    fun `a seek or a new item while buffering throws the paused window away`() {
        val run = Run()
        run.play(seconds = 8)
        run.buffer(seconds = 2)
        judge.reset()
        run.play(seconds = 12)

        assertEquals("a fresh ten seconds from the first sample after the reset", 21_000L, run.firstStepAtMs)
        assertTrue(run.verdicts.mapNotNull { it.second.windowNote }.none { it.startsWith("window resumed") })
    }

    @Test
    fun `a user pause in the middle of the window resets it, buffering does not`() {
        val run = Run()
        run.play(seconds = 6)
        val paused = judge.judge(phone(7_000, rendered = run.rendered, dropped = run.dropped, playing = false))
        run.at = 7_000
        run.play(seconds = 12)

        assertEquals(Kind.NOT_PLAYING, paused.kind)
        assertEquals("window reset: not playing, so nothing is expected to draw", paused.windowNote)
        assertEquals(18_000L, run.firstStepAtMs)
    }

    @Test
    fun `leaving the screen mid window resets it and says why once`() {
        val run = Run()
        run.play(seconds = 5)
        val hidden = (1..3).map { judge.judge(phone(5_000L + it * 1_000, run.rendered, run.dropped, shown = false)) }

        assertEquals(Kind.NOT_WATCHING, hidden.first().kind)
        assertTrue(hidden.first().windowNote!!.startsWith("window reset: no picture is being watched"))
        assertEquals(listOf(null, null), hidden.drop(1).map { it.windowNote })
    }

    @Test
    fun `a decoder replaced while buffering restarts the window instead of judging a negative one`() {
        val run = Run()
        run.play(seconds = 5)
        run.buffer(seconds = 2)
        val resumed = judge.judge(phone(run.at + 1_000, rendered = 3, dropped = 4))

        assertEquals(Kind.WAITING, resumed.kind)
        assertEquals(0L, resumed.idleMs)
        assertTrue(resumed.windowNote!!, resumed.windowNote!!.startsWith("window reset: the decoder was replaced"))
    }

    @Test
    fun `buffering before the first baseline pauses nothing and says nothing`() {
        val verdicts = (1..3).map { judge.judge(phone(it * 1_000L, 100, 10, playing = false, buffering = true)) }

        assertEquals(listOf(Kind.BUFFERING, Kind.BUFFERING, Kind.BUFFERING), verdicts.map { it.kind })
        assertTrue(verdicts.all { it.windowNote == null })
    }

    @Test
    fun `the Pi's frozen position also pauses across buffering instead of restarting`() {
        judge.judge(pi(0, 5_000))
        judge.judge(pi(4_000, 5_000))
        val buffering = judge.judge(pi(6_000, 5_000, playing = false, buffering = true))
        val resumed = judge.judge(pi(8_000, 5_000))
        val early = judge.judge(pi(11_000, 5_000))
        val due = judge.judge(pi(12_000, 5_000))

        assertEquals(Kind.BUFFERING, buffering.kind)
        assertEquals(Kind.WAITING, resumed.kind)
        assertEquals(Kind.WAITING, early.kind)
        assertEquals(Kind.STEP_DOWN, due.kind)
        assertEquals(10_000L, due.idleMs)
    }

    @Test
    fun `frames skipped by silence cuts are not drops, however many there are`() {
        val skippingLots = drawing(seconds = 30, renderedPerSample = 12, droppedPerSample = 0, skippedPerSample = 108)
        val withoutSkips = drawing(
            seconds = 10,
            renderedPerSample = 100,
            droppedPerSample = 20,
            judged = PictureStallJudge(),
        )
        val withSkips = drawing(
            seconds = 10,
            renderedPerSample = 100,
            droppedPerSample = 20,
            skippedPerSample = 1_000,
            judged = PictureStallJudge(),
        )

        assertTrue(skippingLots.none { it.stepDown })
        assertEquals(0.0, skippingLots[5].dropRatio!!, 0.001)
        assertEquals(withoutSkips.last().dropRatio!!, withSkips.last().dropRatio!!, 0.0001)
        assertEquals(20.0 / 120.0, withSkips.last().dropRatio!!, 0.0001)
    }

    @Test
    fun `a window with too few frames to judge does not step down`() {
        val rendered = listOf(1_000, 1_001, 1_001, 1_001, 1_001, 1_001)
        val verdicts = rendered.mapIndexed { i, r -> judge.judge(phone(i * 2_000L, r, i * 3)) }

        assertTrue(verdicts.none { it.stepDown })
    }

    @Test
    fun `one step per window when frames still draw, then another full window before the next`() {
        val first = drawing(seconds = 10, renderedPerSample = 12, droppedPerSample = 108)
        judge.handled(stepped = true)

        val next = drawing(
            seconds = 10,
            renderedPerSample = 12,
            droppedPerSample = 108,
            from = 12_000,
            startRendered = 1_000 + 6 * 12,
            startDropped = 6 * 108,
        )

        assertTrue(first.last().stepDown)
        assertEquals(Kind.WAITING, next.first().kind)
        assertTrue(next.dropLast(1).none { it.stepDown })
        assertTrue(next.last().stepDown)
    }

    @Test
    fun `with nothing lower to step to it gives up once and stays quiet while it keeps dropping`() {
        drawing(seconds = 10, renderedPerSample = 12, droppedPerSample = 108)
        judge.handled(stepped = false)

        val dropping = drawing(
            seconds = 30,
            renderedPerSample = 12,
            droppedPerSample = 108,
            from = 12_000,
            startRendered = 1_000 + 6 * 12,
            startDropped = 6 * 108,
        )
        val windowEnds = dropping.filter { it.kind == Kind.GAVE_UP }

        assertTrue(dropping.none { it.stepDown })
        assertTrue("it said it gave up: ${dropping.map { it.kind }}", windowEnds.isNotEmpty())
        assertTrue(windowEnds.all { it.why.contains("lowest rung") })
    }

    @Test
    fun `a healthy window after giving up on drops lets the next bad window step again`() {
        drawing(seconds = 10, renderedPerSample = 12, droppedPerSample = 108)
        judge.handled(stepped = false)
        val gaveUp = drawing(
            seconds = 10,
            renderedPerSample = 12,
            droppedPerSample = 108,
            from = 12_000,
            startRendered = 1_000 + 6 * 12,
            startDropped = 6 * 108,
        )
        val healthy = drawing(
            seconds = 10,
            renderedPerSample = 120,
            droppedPerSample = 0,
            from = 24_000,
            startRendered = 1_000 + 12 * 12,
            startDropped = 12 * 108,
        )
        val bad = drawing(
            seconds = 20,
            renderedPerSample = 12,
            droppedPerSample = 108,
            from = 36_000,
            startRendered = 1_000 + 12 * 12 + 6 * 120,
            startDropped = 12 * 108,
        )

        assertTrue(gaveUp.any { it.kind == Kind.GAVE_UP })
        assertTrue(healthy.none { it.stepDown || it.kind == Kind.GAVE_UP })
        assertTrue(bad.any { it.stepDown })
    }

    @Test
    fun `a decoder that was replaced mid window restarts the count rather than judging a negative window`() {
        drawing(seconds = 8, renderedPerSample = 12, droppedPerSample = 108)

        val replaced = judge.judge(phone(10_000, rendered = 5, dropped = 5))
        val soon = judge.judge(phone(12_000, rendered = 17, dropped = 113))

        assertFalse(replaced.stepDown)
        assertFalse(soon.stepDown)
    }

    @Test
    fun `the Pi steps down when the position has not moved for ten seconds while the target says playing`() {
        judge.judge(pi(0, 5_000))
        val early = judge.judge(pi(8_000, 5_000))
        val due = judge.judge(pi(10_000, 5_000))

        assertEquals(Kind.WAITING, early.kind)
        assertEquals(Kind.STEP_DOWN, due.kind)
        assertEquals(10_000L, due.idleMs)
    }

    @Test
    fun `a load frozen on its start place is starting, not a picture stall, however long inside the start timeout`() {
        judge.loaded(atMs = 0, fromMs = 129_162)
        judge.judge(pi(1_000, 129_162))

        val verdicts = (3L..43L step 4).map { judge.judge(pi(it * 1_000, 129_162)) }

        assertTrue(verdicts.none { it.stepDown })
        assertTrue(verdicts.all { it.kind == Kind.STARTING })
        assertTrue(judge.isStarting)
        assertTrue(verdicts.first().why, verdicts.first().why.contains("starting: loaded from 129162ms"))
    }

    @Test
    fun `a load that never moves off its start place steps down once the start timeout is over`() {
        judge.loaded(atMs = 0, fromMs = 129_162)
        judge.judge(pi(1_000, 129_162))

        val inside = judge.judge(pi(44_000, 129_162))
        val over = judge.judge(pi(46_000, 129_162))

        assertEquals(Kind.STARTING, inside.kind)
        assertEquals(Kind.STEP_DOWN, over.kind)
        assertFalse(judge.isStarting)
    }

    @Test
    fun `once a load has moved off its start place a later freeze is judged by the ordinary ten seconds`() {
        judge.loaded(atMs = 0, fromMs = 129_162)
        judge.judge(pi(1_000, 129_162))
        judge.judge(pi(13_000, 129_162))

        val moved = judge.judge(pi(15_000, 131_000))
        val early = judge.judge(pi(23_000, 131_000))
        val due = judge.judge(pi(25_000, 131_000))

        assertEquals(Kind.MOVING, moved.kind)
        assertEquals(Kind.WAITING, early.kind)
        assertEquals(Kind.STEP_DOWN, due.kind)
    }

    @Test
    fun `a new item or a reset forgets the load that was being waited on`() {
        judge.loaded(atMs = 0, fromMs = 5_000)
        judge.reset()
        judge.judge(pi(1_000, 5_000))

        val due = judge.judge(pi(11_000, 5_000))

        assertEquals(Kind.STEP_DOWN, due.kind)
    }

    @Test
    fun `the Pi does not step down while the position moves, or after a seek`() {
        var verdict = judge.judge(pi(0, 5_000))
        var at = 2_000L
        var position = 5_000L
        while (at <= 40_000) {
            position += 2_000
            verdict = judge.judge(pi(at, position))
            at += 2_000
        }
        val seek = judge.judge(pi(42_000, 1_000))

        assertEquals(Kind.MOVING, verdict.kind)
        assertEquals(Kind.MOVING, seek.kind)
    }

    @Test
    fun `the Pi does not step down when the target is not playing, and an unreadable position counts as moving`() {
        judge.judge(pi(0, 5_000, playing = false))
        val paused = judge.judge(pi(30_000, 5_000, playing = false))
        val unknown = judge.judge(pi(32_000, null))
        val unknownLater = judge.judge(pi(60_000, null))

        assertEquals(Kind.NOT_PLAYING, paused.kind)
        assertEquals(Kind.WAITING, unknown.kind)
        assertEquals(Kind.MOVING, unknownLater.kind)
    }

    private fun bufferingWith(at: Long, aheadMs: Long?, rendered: Int = 1_050, dropped: Int = 500) =
        phone(at, rendered, dropped, playing = false, buffering = true, ahead = aheadMs)

    private fun baselined() {
        judge.judge(phone(0, rendered = 1_000, dropped = 0))
        judge.judge(phone(2_000, rendered = 1_020, dropped = 200))
    }

    @Test
    fun `buffering with plenty already loaded ahead is the decoder, so the picture steps down at once`() {
        baselined()

        val verdict = judge.judge(bufferingWith(4_000, aheadMs = 46_464))

        assertEquals(Kind.STEP_DOWN, verdict.kind)
        assertTrue(verdict.decoder)
        assertTrue(verdict.why, "buffering with 46 s loaded: the decoder, not the network" in verdict.why)
    }

    @Test
    fun `buffering with almost nothing loaded is the network and does not step the picture down`() {
        baselined()

        val verdict = judge.judge(bufferingWith(4_000, aheadMs = 400))

        assertEquals(Kind.BUFFERING, verdict.kind)
        assertFalse(verdict.stepDown)
        assertFalse(verdict.decoder)
    }

    @Test
    fun `buffering with an unknown amount loaded is not taken for the decoder`() {
        baselined()

        val verdict = judge.judge(bufferingWith(4_000, aheadMs = null))

        assertEquals(Kind.BUFFERING, verdict.kind)
        assertFalse(verdict.decoder)
    }

    @Test
    fun `buffering before the window has a baseline, as after a seek, is not taken for the decoder`() {
        val verdict = judge.judge(bufferingWith(0, aheadMs = 46_464))

        assertEquals(Kind.BUFFERING, verdict.kind)
        assertFalse(verdict.stepDown)
    }

    @Test
    fun `once it has given up at the lowest rung the decoder starvation does not ask again`() {
        baselined()
        judge.judge(bufferingWith(4_000, aheadMs = 46_464))
        judge.handled(stepped = false)
        baselined()

        val verdict = judge.judge(bufferingWith(8_000, aheadMs = 46_464))

        assertFalse(verdict.stepDown)
    }

    @Test
    fun `after a step down the next starved buffering steps down again`() {
        baselined()
        judge.judge(bufferingWith(4_000, aheadMs = 46_464))
        judge.handled(stepped = true)
        baselined()

        val verdict = judge.judge(bufferingWith(8_000, aheadMs = 30_000))

        assertEquals(Kind.STEP_DOWN, verdict.kind)
    }

    @Test
    fun `a slideshow step down is marked as the decoder and a frozen Pi position is not`() {
        starved(from = 0, to = 8_000)
        val slideshow = judge.judge(phone(10_000, rendered = 100, dropped = 500))
        val piJudge = PictureStallJudge()
        piJudge.judge(pi(0, 5_000))
        val frozen = piJudge.judge(pi(10_000, 5_000))

        assertTrue(slideshow.stepDown)
        assertTrue(slideshow.decoder)
        assertTrue(frozen.stepDown)
        assertFalse(frozen.decoder)
    }

    @Test
    fun `the buffering cause is told from how much is loaded ahead`() {
        assertEquals(BufferingCause.Culprit.DECODER, BufferingCause.of(46_464))
        assertEquals(BufferingCause.Culprit.DECODER, BufferingCause.of(BufferingCause.DECODER_AHEAD_MS))
        assertEquals(BufferingCause.Culprit.UNCLEAR, BufferingCause.of(5_000))
        assertEquals(BufferingCause.Culprit.NETWORK, BufferingCause.of(400))
        assertEquals(BufferingCause.Culprit.UNCLEAR, BufferingCause.of(null))
        assertEquals("buffering with 46 s loaded: the decoder, not the network", BufferingCause.describe(46_464))
        assertEquals("buffering with 400 ms loaded: the network", BufferingCause.describe(400))
        assertEquals("buffering with 5000 ms loaded: cause unclear", BufferingCause.describe(5_000))
        assertEquals("buffering with the amount loaded unknown: cause unclear", BufferingCause.describe(null))
    }
}
