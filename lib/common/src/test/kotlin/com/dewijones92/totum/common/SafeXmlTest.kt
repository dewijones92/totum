package com.dewijones92.totum.common

import com.dewijones92.totum.common.testing.HarmonyLikeDocumentBuilderFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.xml.sax.SAXException

class SafeXmlTest {

    private val written = mutableListOf<Pair<String, String>>()

    private val feed = """<?xml version="1.0"?><rss><channel><title>Cymru &amp; co</title></channel></rss>"""
    private val withExternalEntity =
        """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><root>&e;</root>"""
    private val withInternalEntity =
        """<?xml version="1.0"?><!DOCTYPE x [<!ENTITY a "aaaa">]><root>&a;&a;</root>"""
    private val applePlist = """<?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0"><dict><key>rate</key><real>1.0</real></dict></plist>"""

    @Before
    fun setUp() {
        written.clear()
        SafeXml.resetCounts()
        Diag.sink = Diag.Sink { _, tag, message, _ -> written += tag to message }
    }

    @After
    fun tearDown() {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
    }

    @Test
    fun `an ordinary document parses and keeps its text`() {
        val doc = SafeXml.parse("test", feed)

        assertEquals("Cymru & co", doc.getElementsByTagName("title").item(0).textContent)
    }

    @Test
    fun `an ordinary document parses on a parser that refuses every feature toggle`() {
        val doc = HarmonyLikeDocumentBuilderFactory.installed { SafeXml.parse("test", feed) }

        assertEquals("Cymru & co", doc.getElementsByTagName("title").item(0).textContent)
    }

    @Test
    fun `a platform that refuses the toggles is counted and logged once, naming the caller`() {
        val secure = "http://javax.xml.XMLConstants/feature/secure-processing"

        HarmonyLikeDocumentBuilderFactory.installed {
            repeat(3) { SafeXml.parse("the-caller", feed) }
        }

        assertEquals(3L, SafeXml.refusedFeatureCounts().getValue(secure))
        assertEquals(1, written.count { it.second.contains(secure) })
        assertTrue(written.toString(), written.any { it.first == "xml" && it.second.contains("caller=the-caller") })
        assertTrue(written.toString(), written.all { it.second.startsWith("dewidebug") })
    }

    @Test
    fun `a DOCTYPE is refused whether the platform honours the toggles or not`() {
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", withExternalEntity) }
        assertThrows(SafeXml.Refused::class.java) {
            SafeXml.parse("test", """<?xml version="1.0"?><!doctype x><root/>""")
        }
        HarmonyLikeDocumentBuilderFactory.installed {
            assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", withExternalEntity) }
        }
    }

    @Test
    fun `a refusal is a SAXException, so callers that catch bad XML catch it too`() {
        assertThrows(SAXException::class.java) { SafeXml.parse("test", withExternalEntity) }
    }

    @Test
    fun `an ENTITY is refused even when a DOCTYPE is allowed`() {
        assertThrows(SafeXml.Refused::class.java) {
            SafeXml.parse("test", withInternalEntity, SafeXml.Doctype.DECLARATION_ONLY)
        }
        assertThrows(SafeXml.Refused::class.java) {
            SafeXml.parse("test", withExternalEntity.toByteArray(), SafeXml.Doctype.DECLARATION_ONLY)
        }
        HarmonyLikeDocumentBuilderFactory.installed {
            assertThrows(SafeXml.Refused::class.java) {
                SafeXml.parse("test", withInternalEntity, SafeXml.Doctype.DECLARATION_ONLY)
            }
        }
    }

    @Test
    fun `a DOCTYPE with an internal subset or other declarations is refused when only a bare DOCTYPE is allowed`() {
        val subset = """<?xml version="1.0"?><!DOCTYPE x [ <!-- nothing --> ]><root/>"""
        val element = """<?xml version="1.0"?><!DOCTYPE x [<!ELEMENT root EMPTY>]><root/>"""

        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", subset, SafeXml.Doctype.DECLARATION_ONLY) }
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", element, SafeXml.Doctype.DECLARATION_ONLY) }
    }

    @Test
    fun `an Apple plist DOCTYPE is allowed when asked for and its DTD is never fetched`() {
        val plain = SafeXml.parse("test", applePlist, SafeXml.Doctype.DECLARATION_ONLY)
        val harmony = HarmonyLikeDocumentBuilderFactory.installed {
            SafeXml.parse("test", applePlist, SafeXml.Doctype.DECLARATION_ONLY)
        }

        assertEquals("plist", plain.documentElement.tagName)
        assertEquals("plist", harmony.documentElement.tagName)
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", applePlist) }
    }

    @Test
    fun `text that may be UTF-16 is refused because it cannot be checked for a DOCTYPE`() {
        val utf16 = withExternalEntity.toByteArray(Charsets.UTF_16LE)

        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", utf16) }
    }

    @Test
    fun `a refusal is logged with its caller, its reason and its size, but never the document`() {
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("the-caller", withExternalEntity) }

        val line = written.single { it.first == "xml" }.second
        assertTrue(line, line.startsWith("dewidebug caller=the-caller"))
        assertTrue(line, line.contains("${withExternalEntity.length} bytes"))
        assertTrue(line, line.contains("declares an ENTITY"))
        assertFalse(line, line.contains("passwd"))
    }

    @Test
    fun `refused documents are counted`() {
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", withExternalEntity) }
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", withInternalEntity) }

        assertEquals(2L, SafeXml.refusedDocumentCount())
    }

    @Test
    fun `namespace awareness is the caller's choice`() {
        val xml = """<a:root xmlns:a="urn:x"><a:child/></a:root>"""

        assertEquals(
            1,
            SafeXml.parse("test", xml, namespaceAware = true).getElementsByTagNameNS("urn:x", "child").length
        )
        assertEquals(0, SafeXml.parse("test", xml).getElementsByTagNameNS("urn:x", "child").length)
    }
}
