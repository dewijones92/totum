package com.dewijones92.totum.common

import org.junit.Assert.assertEquals
import org.junit.Test

class LabelledTextTest {

    private fun xml(label: String) = """<?xml version="1.0" encoding="$label"?><root>Caffè</root>"""

    @Test
    fun `the sender's word comes before the document's own`() {
        val bytes = xml("ISO-8859-1").toByteArray(Charsets.UTF_8)

        assertEquals(xml("ISO-8859-1"), LabelledText.decode(bytes, Charsets.UTF_8))
    }

    @Test
    fun `with no word from the sender the document's own label is used, after a blank line too`() {
        val text = "\n" + xml("iso-8859-1").replace('"', '\'')

        assertEquals(text, LabelledText.decode(text.toByteArray(Charsets.ISO_8859_1)))
    }

    @Test
    fun `a byte order mark settles it and is not part of the text`() {
        val mark = "\uFEFF"

        assertEquals("Caffè", LabelledText.decode((mark + "Caffè").toByteArray(Charsets.UTF_8), Charsets.ISO_8859_1))
        assertEquals("Caffè", LabelledText.decode((mark + "Caffè").toByteArray(Charsets.UTF_16LE)))
        assertEquals("Caffè", LabelledText.decode((mark + "Caffè").toByteArray(Charsets.UTF_16BE)))
    }

    @Test
    fun `a label that cannot be right, or that nothing knows, is read as UTF-8`() {
        for (label in listOf("utf-16", "UTF-32", "no-such-encoding")) {
            assertEquals(xml(label), LabelledText.decode(xml(label).toByteArray(Charsets.UTF_8)))
        }
    }

    @Test
    fun `text that is not XML is UTF-8, even when it talks about an encoding`() {
        val json = """{"text":"Caffè <?xml version='1.0' encoding='ISO-8859-1'?>"}"""

        assertEquals(json, LabelledText.decode(json.toByteArray(Charsets.UTF_8)))
        assertEquals("", LabelledText.decode(ByteArray(0)))
    }
}
