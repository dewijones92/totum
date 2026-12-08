package com.dewijones92.totum.ytdlp.chaquopy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UpdateActivationTest {

    private val update = CachedUpdate(File("yt_dlp-2026.12.6.whl"), File("yt_dlp_ejs-0.9.0.whl"), "2026.12.6", "0.9.0")

    @Test
    fun `parses the bootstrap's answer`() {
        val answer = UpdateActivation.parse(
            """{"active": false, "detail": "yt-dlp-ejs 0.8.0 is not the 0.9.0", "yt_dlp": "2026.12.06",
                "solver": "0.8.0", "required": "0.9.0"}""",
        )!!

        assertFalse(answer.active)
        assertEquals("0.8.0", answer.solver)
        assertEquals("0.9.0", answer.required)
        assertEquals("2026.12.06", answer.ytDlp)
    }

    @Test
    fun `an answer with no verdict is unreadable rather than a guess`() {
        assertNull(UpdateActivation.parse("""{"detail": "x"}"""))
        assertNull(UpdateActivation.parse("true"))
    }

    @Test
    fun `a rejection line names the reason and every version`() {
        val line = UpdateActivation(false, "mismatch", "2026.12.06", "0.8.0", "0.9.0").describe(update)

        assertTrue(line, line.startsWith("REJECTED"))
        assertTrue(line, "2026.12.6" in line && "0.8.0" in line && "0.9.0" in line && "mismatch" in line)
    }

    @Test
    fun `an active line says whether the solver came from the update or the bundle`() {
        val withSolver = UpdateActivation(true, "", "2026.12.06", "0.9.0", "0.9.0").describe(update)
        val bundled = UpdateActivation(true, "", "2026.12.06", "0.9.0", "0.9.0")
            .describe(update.copy(solver = null))

        assertTrue(withSolver, "ACTIVE" in withSolver && "yt_dlp_ejs-0.9.0.whl" in withSolver)
        assertTrue(bundled, "the bundled one" in bundled)
    }

    @Test
    fun `no cached update says so`() {
        assertTrue(UpdateActivation(false, "no update is cached", null, null, null).describe(null).contains("bundled"))
    }
}
