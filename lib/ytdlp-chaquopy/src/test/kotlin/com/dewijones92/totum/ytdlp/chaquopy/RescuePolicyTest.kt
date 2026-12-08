package com.dewijones92.totum.ytdlp.chaquopy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RescuePolicyTest {

    private val bundled = BundledPair(ytDlp = "2026.12.6", solver = "0.9.0")

    private fun update(version: String, solver: String? = null) = CachedUpdate(
        wheel = File("yt_dlp-$version.whl"),
        solver = solver?.let { File("yt_dlp_ejs-$it.whl") },
        version = version,
        solverVersion = solver,
    )

    @Test
    fun `an incompatible downloaded version is never used over a working bundled one`() {
        val stuckPhone = update("2026.12.6")

        val decision = RescuePolicy.atStart(bundled, stuckPhone, requiredSolver = "0.9.0")

        assertTrue("equal to the bundled yt-dlp, so the bundled one runs: $decision", decision is StartDecision.Drop)
    }

    @Test
    fun `a newer download that needs a solver nobody can supply is dropped`() {
        val decision = RescuePolicy.atStart(bundled, update("2027.01.05"), requiredSolver = "0.10.0")

        assertTrue(decision.why, decision is StartDecision.Drop)
        assertTrue(decision.why, "0.10.0" in decision.why && "0.9.0" in decision.why)
    }

    @Test
    fun `a newer download the bundled solver serves is tried`() {
        val decision = RescuePolicy.atStart(bundled, update("2026.12.20"), requiredSolver = "0.9.0")

        assertTrue(decision.why, decision is StartDecision.Try)
    }

    @Test
    fun `a newer download runs with its own solver when it brought one`() {
        val decision = RescuePolicy.atStart(bundled, update("2027.01.05", solver = "0.10.2"), requiredSolver = "0.10.0")

        assertTrue(decision.why, decision is StartDecision.Try)
        assertTrue(decision.why, "its own wheel" in decision.why)
    }

    @Test
    fun `a stale cached solver of the wrong minor is not trusted over the requirement`() {
        val decision = RescuePolicy.atStart(bundled, update("2027.01.05", solver = "0.8.0"), requiredSolver = "0.10.0")

        assertTrue(decision.why, decision is StartDecision.Drop)
    }

    @Test
    fun `a download older than the bundled one is dropped after an app update`() {
        val decision = RescuePolicy.atStart(bundled, update("2026.11.1"), requiredSolver = "0.9.0")

        assertTrue(decision.why, decision is StartDecision.Drop)
    }

    @Test
    fun `a download that does not say what solver it needs is dropped`() {
        val decision = RescuePolicy.atStart(bundled, update("2026.12.20"), requiredSolver = null)

        assertTrue(decision.why, decision is StartDecision.Drop)
    }

    @Test
    fun `versions compare by number, so yt-dlp's zero padded form equals PyPI's`() {
        assertEquals(0, YtDlpVersions.compare("2026.12.06", "2026.12.6"))
        assertTrue(YtDlpVersions.isNewer("2026.12.10", "2026.12.9"))
        assertTrue(YtDlpVersions.isNewer("2026.12.6.1", "2026.12.6"))
        assertTrue(!YtDlpVersions.isNewer("2026.12.6", "2026.12.06"))
    }
}
