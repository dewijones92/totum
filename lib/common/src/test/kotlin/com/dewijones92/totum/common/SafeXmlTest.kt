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
        assertTrue(line, line.contains("carries a DOCTYPE"))
        assertFalse(line, line.contains("passwd"))
    }

    @Test
    fun `refused documents are counted`() {
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", withExternalEntity) }
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", withInternalEntity) }

        assertEquals(2L, SafeXml.refusedDocumentCount())
    }

    @Test
    fun `a platform fact is said once per process however many documents are parsed`() {
        val secure = "http://javax.xml.XMLConstants/feature/secure-processing"

        HarmonyLikeDocumentBuilderFactory.installed {
            repeat(250) { SafeXml.parse("the-caller", feed) }
        }

        assertEquals(1, written.count { it.second.contains(secure) })
        assertEquals(250L, SafeXml.refusedFeatureCounts().getValue(secure))
    }

    @Test
    fun `the state block carries each refused toggle with its count and the refused documents`() {
        val secure = "http://javax.xml.XMLConstants/feature/secure-processing"

        HarmonyLikeDocumentBuilderFactory.installed {
            repeat(7) { SafeXml.parse("the-caller", feed) }
        }
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", withExternalEntity) }

        val block = SafeXml.diagnostics()
        assertTrue(block.toString(), "$secure=7" in block.getValue("xml.platformRefusals"))
        assertEquals("1", block.getValue("xml.documentsRefused"))
    }

    @Test
    fun `a platform that refuses nothing adds no refusal line to the state block`() {
        SafeXml.parse("test", feed)

        assertEquals("none", SafeXml.diagnostics().getValue("xml.platformRefusals"))
    }

    @Test
    fun `text after the root start is never scanned, so a CDATA description may mention a DOCTYPE or ENTITY`() {
        val notes = """<?xml version="1.0"?><rss><channel><title>t</title>
            <description><![CDATA[<!DOCTYPE html><!ENTITY x "y"> show notes]]></description></channel></rss>"""

        for (mode in SafeXml.Doctype.values()) {
            val doc = SafeXml.parse("test", notes, mode)
            assertTrue(doc.getElementsByTagName("description").item(0).textContent.contains("<!DOCTYPE html>"))
        }
        HarmonyLikeDocumentBuilderFactory.installed { SafeXml.parse("test", notes) }
    }

    @Test
    fun `a DOCTYPE after the root is not well-formed, so the parser rejects it without the text check`() {
        assertThrows(SAXException::class.java) { SafeXml.parse("test", "<root/><!DOCTYPE x>") }
    }

    @Test
    fun `an RSS 0_91 feed with the Netscape public DOCTYPE parses when a bare DOCTYPE is allowed`() {
        val rss091 = """<?xml version="1.0"?>
            <!DOCTYPE rss PUBLIC "-//Netscape Communications//DTD RSS 0.91//EN" "http://my.netscape.com/publish/formats/rss-0.91.dtd">
            <rss version="0.91"><channel><title>Old</title></channel></rss>"""

        assertEquals("rss", SafeXml.parse("test", rss091, SafeXml.Doctype.DECLARATION_ONLY).documentElement.tagName)
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", rss091) }
    }

    @Test
    fun `a prolog comment that mentions a DOCTYPE or ENTITY is not a refusal`() {
        val commented = """<?xml version="1.0"?><!-- <!DOCTYPE x [<!ENTITY a "b">]> --><root/>"""

        for (mode in SafeXml.Doctype.values()) {
            assertEquals("root", SafeXml.parse("test", commented, mode).documentElement.tagName)
        }
    }

    @Test
    fun `a processing instruction that opens a CDATA cannot hide a real DOCTYPE after it`() {
        val sneaky = """<?pi <![CDATA[ ?><!DOCTYPE x [<!ENTITY a "b">]><?pi2 ]]> ?><x/>"""

        for (mode in SafeXml.Doctype.values()) {
            assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", sneaky, mode) }
        }
    }

    @Test
    fun `a prolog that never closes, or holds anything unexpected, is refused rather than guessed at`() {
        val refused = listOf(
            """<?xml version="1.0"?><!-- never closed <root/>""",
            """<?xml version="1.0"?><?pi never closed <root/>""",
            """<?xml version="1.0"?><!ENTITY a "b"><root/>""",
            """<?xml version="1.0"?><![CDATA[x]]><root/>""",
            """<?xml version="1.0"?>junk<root/>""",
            """<?xml version="1.0"?><!DOCTYPE a><!DOCTYPE b><root/>""",
            """<?xml version="1.0"?><!DOCTYPE a SYSTEM "x""",
            """<?xml version="1.0"?><!DOCTYPE a SYSTEM "x" """,
        )

        for (xml in refused) {
            assertThrows(xml, SafeXml.Refused::class.java) {
                SafeXml.parse("test", xml, SafeXml.Doctype.DECLARATION_ONLY)
            }
        }
    }

    @Test
    fun `a quoted greater-than or bracket inside a DOCTYPE literal does not end it or open a subset`() {
        val quoted = """<?xml version="1.0"?><!DOCTYPE x SYSTEM "http://h/a>b[c"><root/>"""

        assertEquals("root", SafeXml.parse("test", quoted, SafeXml.Doctype.DECLARATION_ONLY).documentElement.tagName)
    }

    @Test
    fun `a byte order mark and a prolog of comments and instructions are skipped, then the DOCTYPE is still judged`() {
        val clean = "﻿<?xml version=\"1.0\"?><!-- a --><?pi x?>\n<root/>"
        val hostile = "﻿<?xml version=\"1.0\"?><!-- a --><?pi x?>\n<!DOCTYPE x [<!ENTITY a \"b\">]><root>&a;</root>"

        assertEquals("root", SafeXml.parse("test", clean).documentElement.tagName)
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", hostile, SafeXml.Doctype.DECLARATION_ONLY) }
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

    @Test
    fun `text is parsed as the characters it already is, whatever encoding it says it was`() {
        for (label in listOf("ISO-8859-1", "windows-1251", "utf-16", "UTF-8")) {
            val xml = """<?xml version="1.0" encoding="$label"?><root>Caffè – Привет</root>"""

            assertEquals(label, "Caffè – Привет", SafeXml.parse("test", xml).documentElement.textContent)
            HarmonyLikeDocumentBuilderFactory.installed {
                assertEquals(label, "Caffè – Привет", SafeXml.parse("test", xml).documentElement.textContent)
            }
        }
    }

    @Test
    fun `a blank line or a byte order mark before the XML declaration is dropped`() {
        for (start in listOf("\n", "\r\n  ", "\uFEFF", "\uFEFF\n", "\n\uFEFF")) {
            assertEquals("rss", SafeXml.parse("test", start + feed).documentElement.tagName)
        }
    }

    @Test
    fun `what comes before the declaration, and the encoding it names, open no way past the checks`() {
        val hostile = """<?xml version="1.0" encoding="ISO-8859-1"?>
            <!DOCTYPE x [<!ENTITY e SYSTEM "file:///etc/passwd">]><root>&e;</root>"""

        for (start in listOf("", "\n", "\uFEFF\n")) {
            for (mode in SafeXml.Doctype.values()) {
                assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", start + hostile, mode) }
                HarmonyLikeDocumentBuilderFactory.installed {
                    assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", start + hostile, mode) }
                }
            }
        }
        assertThrows(SafeXml.Refused::class.java) { SafeXml.parse("test", "<root>\u0000</root>") }
    }
}
