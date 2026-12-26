package com.dewijones92.totum.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** `sizeText` does it for a size that code writes. A text that has the unit in it needs the same space. */
class ASizeIsNeverPartedFromItsUnitTest {

    private val parted = Regex("""(\d|%(\d\$)?[ds]) (GB|MB|KB)\b""")
    private val comment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)

    @Test
    fun `no text has an ordinary space between a number and GB, MB or KB`() {
        val files = File("src/main/res/values").listFiles { file -> file.extension == "xml" }.orEmpty()
        assertTrue("the texts were not found", files.isNotEmpty())

        val found = files.flatMap { file ->
            comment.replace(file.readText(), "").lines().filter(parted::containsMatchIn).map { "${file.name}: $it" }
        }

        assertEquals("write \\u00A0 before the unit", emptyList<String>(), found)
        assertTrue(parted.containsMatchIn("under 2 GB is free") && parted.containsMatchIn("(%2\$d KB)"))
    }
}
