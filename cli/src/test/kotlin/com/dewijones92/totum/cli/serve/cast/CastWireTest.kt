package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.playback.cast.control.CastReading
import com.dewijones92.totum.playback.cast.control.CastTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CastWireTest {

    @Test
    fun `a load carries the address, the type, the title and where to start`() {
        val line = CastWire.load("https://x/y.mp4", "video/mp4", "Peppa", 42_000)

        assertEquals(
            """{"cmd":"load","url":"https://x/y.mp4","type":"video/mp4","title":"Peppa","startMs":42000,""" +
                """"streamType":"BUFFERED"}""",
            line,
        )
    }

    @Test
    fun `the plain commands are one line each`() {
        assertEquals("""{"cmd":"pause"}""", CastWire.pause(true))
        assertEquals("""{"cmd":"resume"}""", CastWire.pause(false))
        assertEquals("""{"cmd":"seek","positionMs":5000}""", CastWire.seek(5_000))
        assertEquals("""{"cmd":"volume","percent":3}""", CastWire.volume(3))
        assertEquals("""{"cmd":"stop"}""", CastWire.stop())
        assertEquals("""{"cmd":"release"}""", CastWire.release())
    }

    @Test
    fun `what the helper says is read back as events, and nonsense is ignored`() {
        assertEquals(
            CastEvent.Ready("LG TV", "webOS"),
            CastWire.parse("""{"event":"ready","name":"LG TV","model":"webOS"}"""),
        )
        assertEquals(
            CastEvent.Status("PLAYING", null, 12_000, 60_000),
            CastWire.parse(
                """{"event":"status","state":"PLAYING","idle":null,"positionMs":12000,"durationMs":60000}"""
            ),
        )
        assertEquals(
            CastEvent.Status("IDLE", "FINISHED", 60_000, null),
            CastWire.parse(
                """{"event":"status","state":"IDLE","idle":"FINISHED","positionMs":60000,"durationMs":null}"""
            ),
        )
        assertEquals(
            CastEvent.Failure("no Chromecast"),
            CastWire.parse("""{"event":"error","message":"no Chromecast"}""")
        )
        assertEquals(
            CastEvent.Status("IDLE", "CANCELLED", 0, null, contentId = "https://old"),
            CastWire.parse(
                """{"event":"status","state":"IDLE","idle":"CANCELLED","positionMs":0,""" +
                    """"durationMs":null,"contentId":"https://old"}"""
            ),
        )
        assertEquals(CastEvent.Volume(1), CastWire.parse("""{"event":"volume","percent":1}"""))
        assertEquals(
            CastEvent.Handback(true, "quit the receiver app Totum launched"),
            CastWire.parse("""{"event":"handback","quit":true,"why":"quit the receiver app Totum launched"}"""),
        )
        assertEquals(
            CastEvent.Handback(false, "left it open"),
            CastWire.parse("""{"event":"handback","quit":false,"why":"left it open"}"""),
        )
        assertEquals(
            CastEvent.Note("the TV ran nothing"),
            CastWire.parse("""{"event":"note","message":"the TV ran nothing"}"""),
        )
        assertEquals(CastEvent.Connection("LOST"), CastWire.parse("""{"event":"connection","state":"LOST"}"""))
        assertNull(CastWire.parse("""{"event":"volume"}"""))
        assertNull(CastWire.parse("not json"))
        assertNull(CastWire.parse("""{"event":"mystery"}"""))
    }

    @Test
    fun `a seek the receiver did not take is read back with its place and why`() {
        assertEquals(
            CastEvent.SeekRefused(1_061_450, "Failed to execute seek 1061.45. (the receiver has a media session)"),
            CastWire.parse(
                """{"event":"seekRefused","positionMs":1061450,""" +
                    """"message":"Failed to execute seek 1061.45. (the receiver has a media session)"}""",
            ),
        )
    }

    @Test
    fun `a playing reading moves on with the clock and a paused one stands still`() {
        val playing = CastReading(10_000, 60_000, playing = true, atMs = 1_000)
        val paused = CastReading(10_000, 60_000, playing = false, atMs = 1_000)

        assertEquals(14_000L, playing.positionAt(5_000))
        assertEquals(10_000L, paused.positionAt(5_000))
        assertEquals(10_000L, playing.positionAt(0))
    }

    @Test
    fun `the type comes from the address's own mime, else its extension, else the picture`() {
        assertEquals(
            "video/webm",
            contentTypeOf("https://g/v?mime=video%2Fwebm&x=1", picture = true, processed = false)
        )
        assertEquals("audio/mpeg", contentTypeOf("https://x/a.mp3", picture = false, processed = false))
        assertEquals("video/x-matroska", contentTypeOf("/media/film.mkv", picture = true, processed = false))
        assertEquals("video/mp4", contentTypeOf("https://x/unknown", picture = true, processed = false))
        assertEquals("audio/mpeg", contentTypeOf("https://x/unknown", picture = false, processed = false))
        assertEquals("audio/aac", contentTypeOf("https://x/s/abc.aac", picture = false, processed = true))
    }

    @Test
    fun `configured casts are read as name equals host pairs`() {
        val casts = knownCastsFrom("LG TV=192.168.0.30; Chromecast Ultra = 192.168.0.31 ;bad;=x;y=")

        assertEquals(
            listOf("LG TV" to "192.168.0.30", "Chromecast Ultra" to "192.168.0.31"),
            casts.map { it.name to it.host }
        )
        assertEquals(emptyList<KnownCasts>(), knownCastsFrom(null))
    }

    @Test
    fun `a cast can carry the MAC to wake it with, after an at sign`() {
        val casts = knownCastsFrom(
            "LG TV=192.168.0.219@20:28:BC:6B:F7:F8;Living Room=192.168.0.13;Bad MAC=192.168.0.14@nope;" +
                "Dashes=192.168.0.15@20-28-bc-6b-f7-f9"
        )

        assertEquals(
            listOf(
                Triple("LG TV", "192.168.0.219", "20:28:bc:6b:f7:f8"),
                Triple("Living Room", "192.168.0.13", null),
                Triple("Bad MAC", "192.168.0.14", null),
                Triple("Dashes", "192.168.0.15", "20:28:bc:6b:f7:f9"),
            ),
            casts.map { Triple(it.name, it.host, it.mac) },
        )
    }

    @Test
    fun `the helper's caption tracks are read back, and a caption choice is one line`() {
        assertEquals(
            CastEvent.Tracks(listOf(CastTrack(1, "en", "English"), CastTrack(2, null, null)), listOf(1)),
            CastWire.parse(
                """{"event":"tracks","contentId":"x","tracks":[{"id":1,"language":"en","name":"English"},""" +
                    """{"id":2,"language":null,"name":null},{"language":"fr"}],"active":[1]}"""
            ),
        )
        assertEquals(CastEvent.Tracks(emptyList(), emptyList()), CastWire.parse("""{"event":"tracks"}"""))
        assertEquals("""{"cmd":"captions","trackId":3}""", CastWire.captions(3))
        assertEquals("""{"cmd":"captions","trackId":null}""", CastWire.captions(null))
    }
}
