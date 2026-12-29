package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.CastProblem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class CastReachTest {

    private var clock = 0L
    private val pending = mutableListOf<Pair<Long, () -> Unit>>()
    private val problems = mutableListOf<CastProblem?>()
    private val tvs = object : CastTvPort {
        override fun current(): CastTv? = null
        override fun videos(
            refused: Map<String, String>,
            sent: Map<String, com.dewijones92.totum.domain.QualityLabel>,
        ) = Unit
        override fun problem(now: CastProblem?) {
            problems += now
        }
    }
    private val reach = CastReach(tvs, { clock }, { delay, run -> pending += (clock + delay) to run })

    private val lines = mutableListOf<String>()
    private val sinkBefore = Diag.sink

    @Before
    fun listenToTheLog() {
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
    }

    @After
    fun leaveTheLog() {
        Diag.sink = sinkBefore
    }

    private fun fetchings() = lines.filter { it.endsWith("is fetching from the phone") }.map { it.substringBefore(':') }

    private fun advanceTo(ms: Long) {
        clock = ms
        pending.filter { it.first <= ms }.forEach {
            pending.remove(it)
            it.second()
        }
    }

    @Test
    fun `a TV that asks for nothing after a hand-over is reported`() {
        reach.handedOver("a", "token-a")
        advanceTo(12_000)
        assertEquals(listOf(CastProblem.TV_NOT_FETCHING), problems)
    }

    @Test
    fun `the next item queued behind a playing one raises nothing while the TV fetches the playing one`() {
        reach.handedOver("a", "token-a")
        advanceTo(1_000)
        reach.reached("a", "tv")
        reach.handedOver("b", "token-b")
        advanceTo(5_000)
        reach.reached("a", "tv")
        advanceTo(9_000)
        reach.reached("a", "tv")
        advanceTo(20_000)
        assertEquals(listOf<CastProblem?>(null), problems)
    }

    @Test
    fun `a warning clears when the TV starts fetching`() {
        reach.handedOver("a", "token-a")
        advanceTo(12_000)
        reach.reached("a", "tv")
        assertEquals(listOf(CastProblem.TV_NOT_FETCHING, null), problems)
    }

    @Test
    fun `the log says once for each thing handed over that the TV came for it`() {
        reach.handedOver("a", "token-a")
        repeat(3) { reach.reached("a", "tv") }
        reach.handedOver("b", "token-b")
        reach.reached("a", "tv")
        assertEquals(listOf("a"), fetchings())
        repeat(3) { reach.reached("b", "tv") }
        assertEquals(listOf("a", "b"), fetchings())
        assertEquals("the strip is told once", listOf<CastProblem?>(null), problems)
    }

    @Test
    fun `an item given again in another shape is logged again when the TV comes for it`() {
        reach.handedOver("a", "the original")
        reach.reached("a", "tv")
        reach.handedOver("a", "converted")
        assertEquals(listOf("a"), fetchings())
        repeat(2) { reach.reached("a", "tv") }
        assertEquals(listOf("a", "a"), fetchings())
    }

    @Test
    fun `the TV is not waited on for an item that is only made ready, but from when it begins`() {
        reach.comesLater("b")
        reach.handedOver("b", "token-b")
        advanceTo(60_000)
        assertEquals(emptyList<CastProblem?>(), problems)

        reach.goes("b")
        advanceTo(72_000)
        assertEquals(listOf(CastProblem.TV_NOT_FETCHING), problems)
    }

    @Test
    fun `an item that was let go before it began is waited on when it is played after all`() {
        reach.comesLater("b")
        reach.handedOver("b", "token-b")
        reach.letGo("b")
        reach.goes("b")
        advanceTo(12_000)
        assertEquals(emptyList<CastProblem?>(), problems)

        reach.handedOver("b", "again")
        advanceTo(24_000)
        assertEquals(listOf(CastProblem.TV_NOT_FETCHING), problems)
    }
}
