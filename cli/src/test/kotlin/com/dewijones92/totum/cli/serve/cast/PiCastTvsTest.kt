package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.playback.CastProblem
import com.dewijones92.totum.playback.cast.CastReach
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PiCastTvsTest {

    private val tvs = PiCastTvs()
    private val lg = PiCastTv("LG TV") { "OLED55C14LA" }
    private val ultra = PiCastTv("Chromecast Ultra") { "Chromecast Ultra" }

    @Test
    fun `each item is shown the screen of the TV it was sent to`() {
        tvs.expect("LG TV|a", lg)
        tvs.expect("Chromecast Ultra|b", ultra)

        assertEquals("LG TV", tvs.current("LG TV|a")!!.name)
        assertEquals(4096.coerceAtMost(2160), tvs.current("LG TV|a")!!.screen.maxHeight)
        assertEquals(1080, tvs.current("Chromecast Ultra|b")!!.screen.maxHeight)
        assertNull(tvs.current("someone else|c"))
    }

    @Test
    fun `a video the TV cannot show is a notice that names it and the TV, on that TV only`() {
        tvs.expect("LG TV|a", lg)
        tvs.expect("Chromecast Ultra|b", ultra)

        tvs.videos(mapOf("LG TV|a" to "4K AV1"), emptyMap())

        assertTrue(lg.notice, lg.notice!!.contains("sound only") || lg.notice!!.contains("sound"))
        assertTrue(lg.notice, lg.notice!!.contains("4K AV1"))
        assertNull(ultra.notice)
    }

    @Test
    fun `a video in a container Totum cannot send is a notice in the phone strip's words, naming the container`() {
        tvs.expect("LG TV|a", lg)

        tvs.videos(
            mapOf("LG TV|a" to "in the MPEG-TS container, which Totum can't send"),
            emptyMap(),
        )

        assertEquals(
            "📺 LG TV can't show this video (in the MPEG-TS container, which Totum can't send), " +
                "so it plays the sound only",
            lg.notice,
        )
    }

    @Test
    fun `a picture that is sent clears the notice a refusal left`() {
        tvs.expect("LG TV|a", lg)
        tvs.videos(mapOf("LG TV|a" to "4K AV1"), emptyMap())

        tvs.videos(emptyMap(), mapOf("LG TV|a" to QualityLabel.of(1080, "avc1")))

        assertNull(lg.notice)
    }

    @Test
    fun `what goes for the whole item stands again when a trouble is over`() {
        tvs.expect("LG TV|a", lg)
        lg.note = "🔈 LG TV plays the sound of this"

        tvs.problem(null)
        assertEquals("nothing was wrong", "🔈 LG TV plays the sound of this", lg.notice)
        tvs.problem(CastProblem.TV_NOT_FETCHING)
        assertEquals("⚠️ The TV is not fetching from the Pi", lg.notice)
        tvs.problem(null)
        assertEquals("🔈 LG TV plays the sound of this", lg.notice)
        tvs.failed("LG TV|a", "it could not be read")
        assertEquals("❌ The TV couldn't start it: it could not be read", lg.notice)
        tvs.failed("LG TV|a", null)
        assertEquals("🔈 LG TV plays the sound of this", lg.notice)
    }

    @Test
    fun `the first fetch of all, and the first after everything was let go, take no words away`() {
        tvs.expect("LG TV|a", lg)
        lg.note = "🔈 LG TV plays the sound of this"
        val reach = CastReach(tvs, later = { _, _ -> })

        reach.reached("LG TV|a", "the TV")
        assertEquals("🔈 LG TV plays the sound of this", lg.notice)
        reach.clear()
        reach.reached("LG TV|a", "the TV")
        assertEquals("🔈 LG TV plays the sound of this", lg.notice)
    }

    @Test
    fun `a source nobody can reach is a notice on that TV only, and tells that TV's player which item it was`() {
        tvs.expect("LG TV|a", lg)
        tvs.expect("Chromecast Ultra|b", ultra)
        val told = mutableListOf<Pair<String, String>>()
        lg.onSourceUnreachable = { id, why -> told += id to why }
        ultra.onSourceUnreachable = { id, why -> told += id to why }
        val why = "its source (192.0.2.7:8799) could not be reached: the connection timed out after 20s"

        tvs.sourceUnreachable("LG TV|a", why)

        assertEquals(listOf("LG TV|a" to why), told)
        assertTrue(lg.notice, lg.notice!!.startsWith("❌ LG TV could not play it:"))
        assertTrue(lg.notice, lg.notice!!.contains("192.0.2.7:8799"))
        assertNull(ultra.notice)
    }

    @Test
    fun `a source that is unreachable for an item no TV is expecting is ignored`() {
        val told = mutableListOf<String>()
        lg.onSourceUnreachable = { id, _ -> told += id }

        tvs.sourceUnreachable("LG TV|gone", "its source (x:1) could not be reached: the connection was refused")

        assertTrue(told.isEmpty())
        assertNull(lg.notice)
    }

    @Test
    fun `a problem goes to the TV that was last sent something, and null clears it`() {
        tvs.expect("LG TV|a", lg)

        tvs.problem(CastProblem.TV_NOT_FETCHING)
        assertTrue(lg.notice, lg.notice!!.contains("not fetching"))

        tvs.problem(null)
        assertNull(lg.notice)
    }
}
