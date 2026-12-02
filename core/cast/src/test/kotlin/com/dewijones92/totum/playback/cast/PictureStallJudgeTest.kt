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
    ) = Sample(
        atMs = at,
        playing = playing,
        buffering = buffering,
        positionMs = at,
        hasVideo = hasVideo,
        shown = shown,
        rendered = rendered,
        droppedLate = dropped,
    )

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
    fun `the phone steps down after ten seconds of no rendered frames while the sound plays and frames are being dropped`() {
        val before = starved(from = 0, to = 8_000)
        val after = judge.judge(phone(10_000, rendered = 100, dropped = 500))

        assertEquals(Kind.WAITING, before.kind)
        assertEquals(Kind.STEP_DOWN, after.kind)
        assertTrue(after.stepDown)
        assertEquals(10_000L, after.idleMs)
    }

    @Test
    fun `any rendered frame in the window starts the count again`() {
        starved(from = 0, to = 8_000)

        val moved = judge.judge(phone(10_000, rendered = 101, dropped = 500))
        val later = judge.judge(phone(18_000, rendered = 101, dropped = 900))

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
