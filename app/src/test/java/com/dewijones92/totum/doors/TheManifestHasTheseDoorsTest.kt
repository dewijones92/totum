package com.dewijones92.totum.doors

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class TheManifestHasTheseDoorsTest {
    private val module = File(System.getProperty("user.dir"))
    private val application = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File(module, "src/main/AndroidManifest.xml")).documentElement.children("application").single()
    private val entries = listOf("activity", "activity-alias", "service", "receiver", "provider")
        .flatMap { application.children(it) }

    private fun Element.children(tag: String): List<Element> {
        val nodes = childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }.filter { it.tagName == tag }
    }

    private fun Element.android(name: String): String = getAttribute("android:$name")

    private fun entry(entrance: Entrance) = entries.single { it.android("name").endsWith(".${entrance.entry}") }

    private fun knocksOn(entry: Element): List<String> = entry.children("intent-filter").flatMap { filter ->
        val hosts = filter.children("data").filter { it.android("scheme") == "totum" }
        hosts.map { "totum://${it.android("host")}" }.ifEmpty {
            filter.children("action").map { it.android("name") }
        }
    }

    @Test
    fun `each entrance lets in the doors of the table and nothing else`() {
        (Entrance.entries - Entrance.MAIN).forEach { entrance ->
            val doors = AppDoor.entries.filter { it.entrance == entrance }.map { it.knock }
            assertEquals(entrance.name, doors.sorted(), knocksOn(entry(entrance)).sorted())
        }
        val main = knocksOn(entry(Entrance.MAIN)).toSet()
        val links = AppDoor.entries.filter { it.entrance == Entrance.MAIN }.map { it.knock }
        assertEquals(links.toSet() + "totum://auth", main.filter { it.startsWith("totum://") }.toSet())
    }

    @Test
    fun `the doors of the clock ask for Android's own permission, and steering is shut at first`() {
        listOf(Entrance.TIMERS, Entrance.ALARMS).forEach {
            assertEquals("com.android.alarm.permission.SET_ALARM", entry(it).android("permission"))
        }
        assertEquals("false", entry(Entrance.STEERING).android("enabled"))
    }

    @Test
    fun `a browser reaches only links`() {
        entries.flatMap { it.children("intent-filter") }
            .filter { filter ->
                filter.children("category").any { it.android("name") == "android.intent.category.BROWSABLE" }
            }
            .forEach { filter ->
                assertEquals(
                    listOf("android.intent.action.VIEW"),
                    filter.children("action").map { it.android("name") },
                )
            }
    }

    @Test
    fun `nothing else of Totum is open to other apps than what is known`() {
        val open = entries.filter { it.android("exported") == "true" && it.android("permission").isEmpty() }
            .map { it.android("name").substringAfterLast('.') }
        val doors = listOf(Entrance.OPEN, Entrance.STEERING, Entrance.MAIN).map { it.entry }
        assertEquals((doors + KNOWN).sorted(), open.sorted())
    }

    @Test
    fun `the page for people who write to Totum has every door`() {
        val page = File(module.parentFile, "docs/for-other-apps.md").readText()
        val row = Regex("""^\| `([^`]+)` \|""", RegexOption.MULTILINE)
        val news = listOf(AndroidDoorPorts.TIMER_STARTED, AndroidDoorPorts.TIMER_ENDED)
        assertEquals(AppDoor.entries.map { it.knock } + news, row.findAll(page).map { it.groupValues[1] }.toList())
        listOf(
            AndroidDoorPorts.SECONDS,
            AndroidDoorPorts.EARLY,
            MINUTES,
        ).forEach { assertTrue(it, "`$it`" in page) }
    }

    private companion object {
        val KNOWN = listOf("ExsurgeActivity", "SendHomeActivity")
    }
}
