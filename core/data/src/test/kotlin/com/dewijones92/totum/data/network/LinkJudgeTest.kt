package com.dewijones92.totum.data.network

import com.dewijones92.totum.data.network.LinkQuality.GOOD
import com.dewijones92.totum.data.network.LinkQuality.NONE
import com.dewijones92.totum.data.network.LinkQuality.WEAK
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkJudgeTest {

    private val judge = LinkJudge()

    private fun fine(kbps: Int? = 20_000, metered: Boolean = false) = LinkObservation(true, metered, kbps)

    private val offline = LinkObservation(online = false, metered = true, downstreamKbps = null)

    private fun quality(observation: LinkObservation, at: Long): LinkQuality = judge.judge(observation, at).quality

    @Test
    fun `a validated link with a healthy estimate and no trouble is good`() {
        assertEquals(GOOD, quality(fine(), at = 0))
    }

    @Test
    fun `no usable connection is none at once`() {
        quality(fine(), at = 0)
        assertEquals(NONE, quality(offline, at = 1))
    }

    @Test
    fun `an estimate under the weak limit is weak at once`() {
        assertEquals(WEAK, quality(fine(kbps = LinkJudge.WEAK_BELOW_KBPS - 1), at = 0))
    }

    @Test
    fun `an estimate between the two limits does not flip a good link`() {
        assertEquals(GOOD, quality(fine(kbps = 2_000), at = 0))
        assertEquals(GOOD, quality(fine(kbps = 1_600), at = 1_000))
    }

    @Test
    fun `an estimate between the two limits does not release a weak link`() {
        quality(fine(kbps = 800), at = 0)
        assertEquals(WEAK, quality(fine(kbps = 2_000), at = 1_000))
        assertEquals(
            "even after a long calm, the estimate must reach the upper limit",
            WEAK,
            quality(fine(kbps = 2_000), at = 200_000),
        )
        assertEquals(WEAK, quality(fine(kbps = 2_600), at = 201_000))
        assertEquals(GOOD, quality(fine(kbps = 2_600), at = 201_000 + LinkJudge.CALM_FOR_MS))
    }

    @Test
    fun `an unknown estimate is not evidence`() {
        assertEquals(GOOD, quality(fine(kbps = null), at = 0))
        assertEquals(GOOD, quality(fine(kbps = 0), at = 1))
    }

    @Test
    fun `one trouble is not enough but two close together are`() {
        judge.noteTrouble(LinkTrouble.PLAYBACK_STALL, nowMs = 0)
        assertEquals(GOOD, quality(fine(), at = 1_000))
        judge.noteTrouble(LinkTrouble.STREAM_UNREACHABLE, nowMs = 2_000)
        assertEquals(WEAK, quality(fine(), at = 3_000))
    }

    @Test
    fun `two troubles far apart are not weak`() {
        judge.noteTrouble(LinkTrouble.PLAYBACK_STALL, nowMs = 0)
        judge.noteTrouble(LinkTrouble.PLAYBACK_STALL, nowMs = LinkJudge.TROUBLE_WINDOW_MS + 1)
        assertEquals(GOOD, quality(fine(), at = LinkJudge.TROUBLE_WINDOW_MS + 2))
    }

    @Test
    fun `a connection that drops twice in two minutes is weak`() {
        quality(fine(), at = 0)
        quality(offline, at = 10_000)
        quality(fine(), at = 20_000)
        quality(offline, at = 30_000)
        assertEquals(WEAK, quality(fine(), at = 40_000))
    }

    @Test
    fun `one drop is not weak`() {
        quality(fine(), at = 0)
        quality(offline, at = 10_000)
        assertEquals(GOOD, quality(fine(), at = 20_000))
    }

    @Test
    fun `weak is held until the quiet has lasted, not released the moment the troubles age out`() {
        judge.noteTrouble(LinkTrouble.PLAYBACK_STALL, nowMs = 0)
        judge.noteTrouble(LinkTrouble.PLAYBACK_STALL, nowMs = 1_000)
        assertEquals(WEAK, quality(fine(), at = 2_000))
        val agedOut = LinkJudge.TROUBLE_WINDOW_MS + 2_000
        assertEquals("troubles aged out but no calm yet", WEAK, quality(fine(), at = agedOut))
        assertEquals(WEAK, quality(fine(), at = agedOut + LinkJudge.CALM_FOR_MS - 1))
        assertEquals(GOOD, quality(fine(), at = agedOut + LinkJudge.CALM_FOR_MS))
    }

    @Test
    fun `a new trouble during the calm starts the calm again`() {
        judge.noteTrouble(LinkTrouble.PLAYBACK_STALL, nowMs = 0)
        judge.noteTrouble(LinkTrouble.PLAYBACK_STALL, nowMs = 1_000)
        val agedOut = LinkJudge.TROUBLE_WINDOW_MS + 2_000
        quality(fine(), at = agedOut)
        judge.noteTrouble(LinkTrouble.DOWNLOAD_NETWORK_FAILURE, nowMs = agedOut + 30_000)
        judge.noteTrouble(LinkTrouble.DOWNLOAD_NETWORK_FAILURE, nowMs = agedOut + 31_000)
        assertEquals(WEAK, quality(fine(), at = agedOut + 32_000))
        assertEquals(WEAK, quality(fine(), at = agedOut + 31_000 + LinkJudge.CALM_FOR_MS))
        val agedOutAgain = agedOut + 31_000 + LinkJudge.TROUBLE_WINDOW_MS + 1
        assertEquals("the calm starts again from here", WEAK, quality(fine(), at = agedOutAgain))
        assertEquals(WEAK, quality(fine(), at = agedOutAgain + LinkJudge.CALM_FOR_MS - 1))
        assertEquals(GOOD, quality(fine(), at = agedOutAgain + LinkJudge.CALM_FOR_MS))
    }

    @Test
    fun `a single new trouble during the calm holds weak until a minute after it`() {
        judge.noteTrouble(LinkTrouble.PLAYBACK_STALL, nowMs = 0)
        judge.noteTrouble(LinkTrouble.PLAYBACK_STALL, nowMs = 1_000)
        assertEquals(WEAK, quality(fine(), at = 2_000))
        val agedOut = LinkJudge.TROUBLE_WINDOW_MS + 2_000
        quality(fine(), at = agedOut)
        val lone = agedOut + 30_000
        judge.noteTrouble(LinkTrouble.DOWNLOAD_NETWORK_FAILURE, nowMs = lone)

        assertEquals(
            "the calm began at agedOut, but a trouble 30 s ago is not calm",
            WEAK,
            quality(fine(), at = agedOut + LinkJudge.CALM_FOR_MS),
        )
        assertEquals(WEAK, quality(fine(), at = lone + LinkJudge.CALM_FOR_MS - 1))
        assertEquals(GOOD, quality(fine(), at = lone + LinkJudge.CALM_FOR_MS))
    }

    @Test
    fun `it does not flap on a link that wobbles around the weak limit`() {
        val seen = mutableListOf<LinkQuality>()
        listOf(1_600, 1_400, 1_600, 1_450, 1_700, 1_300, 1_900, 1_550).forEachIndexed { i, kbps ->
            seen += quality(fine(kbps = kbps), at = i * 5_000L)
        }
        val changes = seen.zipWithNext().count { (a, b) -> a != b }
        assertEquals("good, then weak from the first low reading and never released: $seen", 1, changes)
    }

    @Test
    fun `the verdict carries the inputs it was made from`() {
        judge.noteTrouble(LinkTrouble.PLAYBACK_STALL, nowMs = 0)
        judge.noteTrouble(LinkTrouble.STREAM_UNREACHABLE, nowMs = 1)
        val why = judge.judge(fine(kbps = 900, metered = true), nowMs = 2).why
        listOf("900 kbps", "metered=true", "linkKbps=900", "troubles=2", "PLAYBACK_STALL", "STREAM_UNREACHABLE")
            .forEach { assertTrue("\"$why\" should mention $it", why.contains(it)) }
    }
}
