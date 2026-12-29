package com.dewijones92.totum.playback.cast.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhichSoundIsWhichTest {

    @Test
    fun `each container's own name for a sound comes to the same sound`() {
        mapOf(
            Sounds.AAC to listOf(Sounds.ofMatroska("A_AAC"), Sounds.ofMp4("mp4a"), Sounds.ofTransport(0x0F)),
            Sounds.AC3 to listOf(Sounds.ofMatroska("A_AC3"), Sounds.ofMp4("ac-3"), Sounds.ofTransport(0x81)),
            Sounds.E_AC3 to listOf(Sounds.ofMatroska("A_EAC3"), Sounds.ofMp4("ec-3"), Sounds.ofTransport(0x87)),
            Sounds.DTS to listOf(Sounds.ofMatroska("A_DTS"), Sounds.ofMp4("dtsc"), Sounds.ofTransport(0x82)),
            Sounds.DTS_HD to listOf(Sounds.ofMatroska("A_DTS/MA"), Sounds.ofMp4("dtsh")),
            Sounds.TRUE_HD to listOf(Sounds.ofMatroska("A_TRUEHD"), Sounds.ofMp4("mlpa"), Sounds.ofTransport(0x83)),
        ).forEach { (sound, names) -> names.forEach { assertEquals(sound, it) } }
        assertNull(Sounds.ofMatroska("A_SOMETHING"))
        assertNull(Sounds.ofMp4("what"))
        assertNull(Sounds.ofTransport(0x1B))
    }

    @Test
    fun `a sound on a renderer's list is heard under any of its names, and one that is not there is not a no`() {
        val list = SinkList("http-get:*:video/mp4:*,http-get:*:audio/x-dts:*,http-get:*:AUDIO/AC3:*")

        assertEquals(Takes.YES, list.hears(Sounds.DTS))
        assertEquals(Takes.YES, list.hears(Sounds.AC3))
        assertEquals(Takes.NOT_SAID, list.hears(Sounds.TRUE_HD))
        assertEquals(Takes.NOT_SAID, SinkList("").hears(Sounds.DTS))
    }
}
