package com.dewijones92.totum.cli.serve.jellyfin

import com.dewijones92.totum.data.jellyfin.JellyfinVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JellyfinVideoFactsTest {

    private fun video(vararg streams: String): JellyfinVideo? = JellyfinBrowse.parse(
        """{"Items":[{"Id":"0123456789abcdef","Name":"A film","Type":"Movie","MediaSources":[
           {"Id":"src","MediaStreams":[${streams.joinToString()}]}]}]}""",
    ).single().video

    private fun stream(codec: String, facts: String) =
        """{"Type":"Video","Codec":"$codec","Width":3840,"Height":2160,$facts}"""

    @Test
    fun `a film's codec, profile, level and size are kept as one codec string and a size`() {
        assertEquals(
            JellyfinVideo("hvc1.2.4.L150", 3840, 2160),
            video(stream("hevc", """"Profile":"Main 10","Level":150,"BitDepth":10""")),
        )
        assertEquals(
            JellyfinVideo("hvc1.1.6.L120", 3840, 2160),
            video(stream("hevc", """"Profile":"Main","Level":120,"BitDepth":8""")),
        )
        assertEquals("avc1.640028", video(stream("h264", """"Profile":"High","Level":40"""))?.codec)
        assertEquals("avc1.6E0029", video(stream("h264", """"Profile":"High 10","Level":41"""))?.codec)
        assertEquals("vp09.02.00.10", video(stream("vp9", """"Profile":"Profile 2","Level":-9,"BitDepth":10"""))?.codec)
        assertEquals("av01.0.13M.10", video(stream("av1", """"Profile":"Main","Level":13,"BitDepth":10"""))?.codec)
    }

    @Test
    fun `the film's own picture is used, not a cover drawn as a video, and an unknown one says nothing`() {
        val cover = """{"Type":"Video","Codec":"mjpeg","Width":600,"Height":900}"""
        val audio = """{"Type":"Audio","Codec":"eac3"}"""

        assertEquals("hvc1.1.6.L0", video(cover, audio, stream("hevc", """"Index":2"""))?.codec)
        assertNull(video(cover, audio))
        assertNull(video("""{"Type":"Video","Codec":"hevc"}"""))
        assertNull(JellyfinBrowse.parse("""{"Items":[{"Id":"0123456789abcdef","Name":"B"}]}""").single().video)
    }
}
