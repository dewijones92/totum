package com.dewijones92.totum.playback

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadWorthTest {

    private fun refusal(
        itag: String = "251",
        length: Long = 5_000_000,
        xtags: String = "",
        wanted: List<String> = listOf("en-GB"),
    ) = DownloadWorth.refusal(OfferedSound(itag, length, xtags), wanted, longest = 10_000_000)

    @Test
    fun `YouTube's full-quality sounds may become a download`() {
        listOf("140", "141", "251", "774").forEach { assertNull(it, refusal(itag = it)) }
    }

    @Test
    fun `a low-quality or unknown sound may not`() {
        listOf("139", "249", "250", "599", "600", "9999").forEach { assertNotNull(it, refusal(itag = it)) }
    }

    @Test
    fun `a volume-levelled or voice-boosted version may not, also when it names its track`() {
        assertNotNull(refusal(xtags = "drc%3D1"))
        assertNotNull(refusal(xtags = "vb%3D1"))
        assertNotNull(refusal(xtags = "acont%3Doriginal%3Adrc%3D1%3Alang%3Den"))
        assertNotNull(refusal(xtags = "drc=1"))
    }

    @Test
    fun `a dubbed track may not, unless it is the language a download looks for`() {
        val german = "acont%3Ddubbed-auto%3Alang%3Dde-DE"

        assertNotNull(refusal(xtags = german))
        assertNotNull(refusal(xtags = german, wanted = emptyList()))
        assertNull(refusal(xtags = german, wanted = listOf("de")))
    }

    @Test
    fun `an original track may in the language a download looks for, or when no language is asked for`() {
        val english = "acont%3Doriginal%3Alang%3Den-US"

        assertNull(refusal(xtags = english))
        assertNull(refusal(xtags = english, wanted = emptyList()))
        assertNotNull(refusal(xtags = english, wanted = listOf("de", "en")))
    }

    @Test
    fun `a sound too long for the playback cache may not`() {
        assertNull(refusal(length = 10_000_000))
        val why = refusal(length = 10_000_001).orEmpty()
        assertTrue(why, "10000001" in why)
    }

    @Test
    fun `a copy needs room for what the cache still lacks and for the file itself`() {
        assertNull(DownloadWorth.roomRefusal(length = 100, held = 0, free = 200))
        assertNotNull(DownloadWorth.roomRefusal(length = 100, held = 0, free = 199))
        assertNull(DownloadWorth.roomRefusal(length = 100, held = 100, free = 100))
        assertNotNull(DownloadWorth.roomRefusal(length = 100, held = 100, free = 99))
    }
}
