package com.dewijones92.totum.playback.cast.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhatAReceiverSaysItPlaysTest {
    private val tv = CanPlay(
        picture = listOf(
            CanPlay.Picture("video/hevc", DecodedBy.SOFTWARE, height = 720, bits = 10),
            CanPlay.Picture("video/hevc", DecodedBy.HARDWARE, height = 2160, fps = 60, bits = 8),
            CanPlay.Picture("video/av01"),
        ),
        sound = listOf(
            CanPlay.Sound("audio/eac3", DecodedBy.SOFTWARE, channels = 8),
            CanPlay.Sound("audio/eac3", DecodedBy.PASSED_ON, channels = 6),
        ),
        hdr = setOf(Hdr.HDR10, Hdr.HDR10_PLUS, Hdr.HLG, Hdr.DOLBY_VISION),
    )

    @Test
    fun `every way, kind and reason comes back as it was sent`() {
        val ways = CanPlay(sound = DecodedBy.entries.map { CanPlay.Sound("audio/ac3", it) }, hdr = emptySet())
        listOf(tv, ways, CanPlay(), CanPlay(picture = emptyList())).forEach {
            assertEquals(it, CanPlay.read(it.onTheWire()))
        }
        CannotPlay.Part.entries.forEach { part ->
            val all = CannotPlay.Why.entries.map { CannotPlay(part, it) } +
                CannotPlay(part, CannotPlay.Why.TOO_SLOW, "video/hevc", "hvc1.2", 1080, 24, 10, Hdr.HDR10, 6)
            assertEquals(all, CannotPlay.read(CannotPlay.onTheWire(all)))
        }
    }

    @Test
    fun `the best way that fits is the answer`() {
        assertEquals(Says.Yes(DecodedBy.HARDWARE), tv.picture("video/hevc", height = 1080, fps = 24, bits = 8))
        assertEquals(Says.Yes(DecodedBy.SOFTWARE), tv.picture("Video/HEVC", height = 720, bits = 10))
        assertEquals(Says.No, tv.picture("video/hevc", height = 1080, bits = 10))
        assertEquals(Says.No, tv.picture("video/hevc", height = 1080, fps = 120, bits = 8))
        assertEquals(Says.Yes(DecodedBy.PASSED_ON), tv.sound("audio/eac3", channels = 6))
        assertEquals(Says.Yes(DecodedBy.SOFTWARE), tv.sound("audio/eac3", channels = 8))
    }

    @Test
    fun `a limit that nobody named is no limit`() {
        assertEquals(Says.Yes(DecodedBy.OTHER), tv.picture("video/av01", height = 4320, fps = 120, bits = 12))
        assertEquals(Says.Yes(DecodedBy.HARDWARE), tv.picture("video/hevc"))
    }

    @Test
    fun `what is not listed cannot be played, and what was not said is not known`() {
        assertEquals(Says.No, tv.picture("video/mpeg2"))
        assertEquals(Says.No, CanPlay(sound = emptyList()).sound("audio/ac3"))
        assertEquals(Says.Nothing, CanPlay().picture("video/avc"))
        assertEquals(Says.Nothing, CanPlay(picture = emptyList()).sound("audio/ac3"))
    }

    @Test
    fun `what a later version says is read as far as it is understood`() {
        val later = """{"picture":[{"kind":"video/hevc","by":"a-way-of-later","height":2160,"tiles":4},""" +
            """{"by":"hardware"},{"kind":"video/avc","height":"tall"},7],""" +
            """"sound":"all of it","hdr":["hdr20","hlg"],"smell":[1]}"""

        val said = CanPlay.read(later)!!

        assertEquals(listOf(CanPlay.Picture("video/hevc", DecodedBy.OTHER, 2160)), said.picture)
        assertNull("not known, which is not the same as none", said.sound)
        assertEquals(setOf(Hdr.HLG), said.hdr)
        assertNull(CanPlay.read("""{"sound":[{"name":"x"}]}""")!!.sound)

        val cannot = """[{"part":"smell","why":"no-decoder"},""" +
            """{"part":"picture","why":"a-reason-of-later","hdr":"hdr20","kind":"video/avc"}]"""
        val expected = CannotPlay(CannotPlay.Part.PICTURE, CannotPlay.Why.OTHER, "video/avc")
        assertEquals(listOf(expected), CannotPlay.read(cannot))
    }

    @Test
    fun `beside an entry that nobody could read, what is missing is not known`() {
        val entries = """[{"kind":"video/avc","height":1080},{"codec":"video/hevc"}]"""
        val said = CanPlay.read("""{"picture":$entries,"sound":[{"kind":"audio/ac3","channels":6},7]}""")!!

        assertEquals(Says.Yes(DecodedBy.OTHER), said.picture("video/avc", height = 720))
        assertEquals(Says.Nothing, said.picture("video/hevc"))
        assertEquals("the lost entry may be this one", Says.Nothing, said.picture("video/avc", height = 2160))
        assertEquals(Says.Yes(DecodedBy.OTHER), said.sound("audio/ac3", channels = 2))
        assertEquals(Says.Nothing, said.sound("audio/eac3"))

        val many = CanPlay(sound = List(300) { CanPlay.Sound("audio/kind-$it") })
        assertEquals("there is a bound on what is read", Says.Nothing, CanPlay.read(many.onTheWire())!!.sound("audio/x"))
    }

    @Test
    fun `an older one says nothing, and nonsense is nothing said`() {
        listOf(null, "", " ", "{", "[]", "7", "null").forEach { assertNull("\"$it\"", CanPlay.read(it)) }
        listOf(null, "", " ", "[", "{}", "7", "null", "[null]").forEach {
            assertEquals("\"$it\"", emptyList<CannotPlay>(), CannotPlay.read(it))
        }
        assertEquals("", CannotPlay.onTheWire(emptyList()))
    }

    @Test
    fun `a file cannot make the report endless`() {
        val said = CannotPlay.onTheWire(listOf(CannotPlay(CannotPlay.Part.PICTURE, codecs = "x".repeat(20_000))))

        assertEquals(100, CannotPlay.read(said).single().codecs!!.length)
    }
}
