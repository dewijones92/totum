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
    fun `buffering never counts as dropping and restarts the window`() {
        var rendered = 1_000
        var dropped = 0
        val verdicts = (0..9).map { i ->
            val buffering = i == 3
            rendered += 12
            dropped += 108
            judge.judge(phone(i * 2_000L, rendered, dropped, playing = !buffering, buffering = buffering))
        }

        assertEquals(Kind.BUFFERING, verdicts[3].kind)
        assertTrue("the window starts again after buffering", verdicts.subList(0, 9).none { it.stepDown })
        assertEquals("a full ten seconds after buffering", Kind.STEP_DOWN, verdicts[9].kind)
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
}
