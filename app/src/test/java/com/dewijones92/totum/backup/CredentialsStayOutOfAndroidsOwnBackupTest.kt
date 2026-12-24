package com.dewijones92.totum.backup

import com.dewijones92.totum.data.diagnostics.PreferenceFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class CredentialsStayOutOfAndroidsOwnBackupTest {

    private val rules: Element = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/res/xml/data_extraction_rules.xml")).documentElement

    private fun leftOut(section: String): Set<String> {
        val excludes = (rules.getElementsByTagName(section).item(0) as Element).getElementsByTagName("exclude")
        return (0 until excludes.length).map { excludes.item(it) as Element }
            .filter { it.getAttribute("domain") == "sharedpref" }
            .map { it.getAttribute("path").removeSuffix(".xml") }
            .toSet()
    }

    @Test
    fun `every credential store is left out of cloud backup and of a move to a new phone`() {
        val stores = PreferenceFiles.CREDENTIALS + SETTINGS

        listOf("cloud-backup", "device-transfer").forEach { section ->
            assertEquals("missing from $section", emptyList<String>(), stores - leftOut(section))
        }
        assertEquals(leftOut("cloud-backup"), leftOut("device-transfer"))
    }

    @Test
    fun `a class that opens a preferences file and speaks of secrets has its file left out`() {
        val speaking = listOf("src/main/java", "../core/playback/src/main/kotlin")
            .flatMap { root -> File(root).walkTopDown().filter { it.extension == "kt" } }
            .filter { it.name !in WIRING }
            .map { it.name to it.readLines().filterNot(::isAside).joinToString("\n") }
            .filter { (_, code) -> OPENS in code && SECRET.containsMatchIn(code) }

        assertTrue("the scan found nothing: ${File(".").absolutePath}", speaking.size >= KNOWN_STORES)
        val forgotten = speaking.filter { (_, code) -> STORE_NAME.findAll(code).none { it.groupValues[1] in excluded } }
        assertEquals("not in data_extraction_rules.xml", emptyList<String>(), forgotten.map { it.first })
    }

    private val excluded: Set<String> get() = leftOut("cloud-backup")

    private fun isAside(line: String): Boolean =
        line.trimStart().let { it.startsWith("import ") || it.startsWith("*") || it.startsWith("/") }

    private companion object {
        const val SETTINGS = "totum_settings"
        const val OPENS = "getSharedPreferences("
        const val KNOWN_STORES = 5
        val SECRET = Regex("Token|Credential|Secret|Password|ApiKey|Visitor")
        val STORE_NAME = Regex("\"([A-Za-z0-9_-]+)\"")
        val WIRING = setOf("AppContainer.kt", "TotumApplication.kt", "StateDumpSource.kt")
    }
}
