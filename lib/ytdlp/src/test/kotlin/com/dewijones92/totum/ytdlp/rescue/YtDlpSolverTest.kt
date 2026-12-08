package com.dewijones92.totum.ytdlp.rescue

import com.dewijones92.totum.ytdlp.contract.YtDlpWheels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpSolverTest {

    @Test
    fun `reads the solver version yt-dlp's own code checks`() {
        val wheel = YtDlpWheels.ytDlp("0.9.0")

        assertEquals("0.9.0", YtDlpSolver.requiredBy(wheel))
    }

    @Test
    fun `falls back to the version the wheel's metadata pins`() {
        val wheel = YtDlpWheels.zip(
            "yt_dlp/__init__.py" to "",
            "yt_dlp-2026.12.6.dist-info/METADATA" to
                "Name: yt-dlp\nRequires-Dist: brotli; extra == 'default'\n" +
                "Requires-Dist: yt-dlp-ejs==0.9.0; extra == 'default'\n",
        )

        assertEquals("0.9.0", YtDlpSolver.requiredBy(wheel))
    }

    @Test
    fun `prefers the code over the metadata when they differ`() {
        val wheel = YtDlpWheels.zip(
            "yt_dlp/extractor/youtube/jsc/_builtin/vendor/_info.py" to "VERSION = '0.9.1'\n",
            "yt_dlp-x.dist-info/METADATA" to "Requires-Dist: yt-dlp-ejs==0.8.0; extra == 'default'\n",
        )

        assertEquals("0.9.1", YtDlpSolver.requiredBy(wheel))
    }

    @Test
    fun `a wheel that names no solver gives null`() {
        assertNull(YtDlpSolver.requiredBy(YtDlpWheels.ytDlp(null)))
    }

    @Test
    fun `the same minor version is accepted and any other is not, as yt-dlp itself decides`() {
        assertTrue(YtDlpSolver.accepts("0.9.0", "0.9.0"))
        assertTrue(YtDlpSolver.accepts("0.9.0", "0.9.7"))
        assertFalse(YtDlpSolver.accepts("0.9.0", "0.8.0"))
        assertFalse(YtDlpSolver.accepts("0.9.0", "0.10.0"))
        assertFalse(YtDlpSolver.accepts("0.9.0", "1.9.0"))
        assertTrue(YtDlpSolver.accepts("0.9", "0.9.0"))
        assertFalse(YtDlpSolver.accepts("unknown", "unknown"))
        assertFalse(YtDlpSolver.accepts("0.9.0", "dev"))
    }
}
