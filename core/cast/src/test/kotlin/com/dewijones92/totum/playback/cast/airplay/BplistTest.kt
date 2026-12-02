package com.dewijones92.totum.playback.cast.airplay

import com.dewijones92.totum.common.testing.HarmonyLikeDocumentBuilderFactory
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@Suppress("UNCHECKED_CAST")
class BplistTest {

    @Test
    fun `round-trips LG playbackInfo, insertPlayQueueItem, seek, and setup plists`() {
        val innerData = Bplist.encode(
            mapOf(
                "type" to "insertPlayQueueItem",
                "item" to mapOf(
                    "uuid" to "E3C14801-D8AB-426D-844E-B83324F81720",
                    "Content-Location" to "http://192.168.0.5:8771/c/ab12/hls.m3u8",
                    "mediaType" to "streaming",
                    "playbackRestrictions" to 0,
                    "referenceRestrictions" to 3,
                    "supportsIntegratedTimeline" to false,
                    "Start-Position" to mapOf(
                        "flags" to 1,
                        "value" to 12_500_000_000L,
                        "epoch" to 0,
                        "timescale" to 1_000_000_000L,
                    ),
                ),
            ),
        )
        val outer = mapOf("params" to mapOf("data" to innerData))
        val encoded = Bplist.encode(outer)
        assertTrue(String(encoded, 0, 8, Charsets.US_ASCII) == "bplist00")

        val decodedOuter = Bplist.decode(encoded) as Map<String, Any>
        val decodedParams = decodedOuter["params"] as Map<String, Any>
        val decodedInnerBytes = decodedParams["data"] as ByteArray
        assertArrayEquals(innerData, decodedInnerBytes)

        val decodedInner = Bplist.decode(decodedInnerBytes) as Map<String, Any>
        assertEquals("insertPlayQueueItem", decodedInner["type"])
        val item = decodedInner["item"] as Map<String, Any>
        assertEquals("streaming", item["mediaType"])
        assertEquals(false, item["supportsIntegratedTimeline"])
        val start = item["Start-Position"] as Map<String, Any>
        assertEquals(12_500_000_000L, start["value"])
        assertEquals(1_000_000_000L, start["timescale"])
    }

    @Test
    fun `round-trips unicode strings, negative ints, doubles, large arrays, and byte arrays`() {
        val longList = (0 until 20).map { it.toLong() }
        val bigData = ByteArray(300) { (it and 0xFF).toByte() }
        val payload = mapOf(
            "boolTrue" to true,
            "boolFalse" to false,
            "zero" to 0,
            "u8" to 200,
            "u16" to 50_000,
            "u32" to 3_000_000_000L,
            "neg" to -42L,
            "rate" to 1.5,
            "unicode" to "Cymru — 📺 テスト",
            "longAscii" to "a".repeat(40),
            "list" to longList,
            "blob" to bigData,
        )

        val decoded = Bplist.decode(Bplist.encode(payload)) as Map<String, Any>

        assertEquals(true, decoded["boolTrue"])
        assertEquals(false, decoded["boolFalse"])
        assertEquals(0L, decoded["zero"])
        assertEquals(200L, decoded["u8"])
        assertEquals(50_000L, decoded["u16"])
        assertEquals(3_000_000_000L, decoded["u32"])
        assertEquals(-42L, decoded["neg"])
        assertEquals(1.5, decoded["rate"] as Double, 1e-9)
        assertEquals("Cymru — 📺 テスト", decoded["unicode"])
        assertEquals("a".repeat(40), decoded["longAscii"])
        assertEquals(longList, decoded["list"])
        assertArrayEquals(bigData, decoded["blob"] as ByteArray)
    }

    @Test
    fun `decodeAny handles both binary plists and AirPlay v1 XML plists`() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0"><dict>
                <key>duration</key><real>180.5</real>
                <key>position</key><real>12.25</real>
                <key>rate</key><real>1.0</real>
                <key>readyToPlay</key><true/>
                <key>playbackBufferEmpty</key><false/>
                <key>stallCount</key><integer>2</integer>
            </dict></plist>""".toByteArray(Charsets.UTF_8)

        val decoded = Bplist.decodeAny(xml) as Map<String, Any>
        assertEquals(180.5, decoded["duration"] as Double, 1e-9)
        assertEquals(12.25, decoded["position"] as Double, 1e-9)
        assertEquals(1.0, decoded["rate"] as Double, 1e-9)
        assertEquals(true, decoded["readyToPlay"])
        assertEquals(false, decoded["playbackBufferEmpty"])
        assertEquals(2L, decoded["stallCount"])

        val bin = Bplist.encode(mapOf("eventPort" to 7001))
        val binDecoded = Bplist.decodeAny(bin) as Map<String, Any>
        assertEquals(7001L, binDecoded["eventPort"])
    }

    @Test
    fun `an XML plist decodes on Android's Harmony XML parser, which refuses every feature toggle`() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0"><dict><key>rate</key><real>1.0</real><key>readyToPlay</key><true/></dict></plist>"""
            .toByteArray(Charsets.UTF_8)

        val decoded = HarmonyLikeDocumentBuilderFactory.installed { Bplist.decodeAny(xml) } as Map<*, *>

        assertEquals(1.0, decoded["rate"] as Double, 1e-9)
        assertEquals(true, decoded["readyToPlay"])
    }

    @Test
    fun `an XML plist that declares an entity is refused rather than expanded`() {
        val hostile = """<?xml version="1.0"?>
            <!DOCTYPE plist [<!ENTITY e SYSTEM "file:///etc/passwd">]>
            <plist version="1.0"><dict><key>k</key><string>&e;</string></dict></plist>""".toByteArray(Charsets.UTF_8)

        assertThrows(org.xml.sax.SAXException::class.java) { Bplist.decodeAny(hostile) }
        assertThrows(org.xml.sax.SAXException::class.java) {
            HarmonyLikeDocumentBuilderFactory.installed { Bplist.decodeAny(hostile) }
        }
    }

    @Test
    fun `rejects truncated or non-bplist payloads`() {
        assertThrows(IOException::class.java) { Bplist.decode(ByteArray(10)) }
        assertThrows(IOException::class.java) { Bplist.decode("notplist".toByteArray() + ByteArray(40)) }
        assertThrows(IOException::class.java) { Bplist.decodeAny("plain text".toByteArray()) }
    }
}
