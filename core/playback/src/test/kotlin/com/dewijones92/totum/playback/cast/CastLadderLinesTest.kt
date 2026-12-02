package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.playback.VideoRung
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastLadderLinesTest {

    private val url = HttpUrl.of("https://rr.test/videoplayback?itag=299")

    @Test
    fun `a rung survives the trip through its line with its frame rate`() {
        val line = CastLadderLines.encode(VideoRung(url, 1080, "avc1.64002a", fps = 60))

        assertEquals(CastRung(url.value, 1080, "avc1.64002a", 60), CastLadderLines.decode(line))
    }

    @Test
    fun `a rung with no codec and no frame rate comes back with neither`() {
        val line = CastLadderLines.encode(VideoRung(url, 720, null))

        assertEquals(CastRung(url.value, 720, null, null), CastLadderLines.decode(line))
    }

    @Test
    fun `a line written before frame rates existed still reads, with no frame rate`() {
        assertEquals(
            CastRung("https://rr.test/v", 480, "vp9", null),
            CastLadderLines.decode("480\tvp9\thttps://rr.test/v"),
        )
    }

    @Test
    fun `a line that is not a rung reads as nothing`() {
        assertNull(CastLadderLines.decode("not a rung"))
        assertNull(CastLadderLines.decode("tall\tvp9\t\thttps://rr.test/v"))
    }
}
