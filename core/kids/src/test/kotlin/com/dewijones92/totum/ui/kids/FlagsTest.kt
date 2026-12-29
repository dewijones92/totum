package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class FlagsTest {
    @Test
    fun `every language has its own flag`() = assertEquals(
        mapOf(
            Language.MANDARIN to R.drawable.kids_flag_tw,
            Language.WELSH to R.drawable.kids_flag_gb_wls,
            Language.ENGLISH to R.drawable.kids_flag_gb,
        ),
        Language.entries.associateWith { it.flag },
    )

    @Test
    fun `no two languages share a flag`() =
        assertEquals(Language.entries.size, Language.entries.map { it.flag }.toSet().size)

    @Test
    fun `all flags have the one shape they are shown in`() {
        val files = File("src/main/res/drawable").listFiles { file -> file.name.startsWith("kids_flag_") }.orEmpty()
        assertEquals(Language.entries.size, files.size)
        files.map { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it).documentElement }
            .forEach { assertEquals(FLAG_SHAPE, it.reads("viewportWidth") / it.reads("viewportHeight"), 0f) }
    }

    private fun Element.reads(what: String) = getAttribute("android:$what").toFloat()
}
