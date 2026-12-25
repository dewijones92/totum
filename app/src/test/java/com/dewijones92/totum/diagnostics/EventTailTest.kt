package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.writeTextReplacing
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EventTailTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Before
    fun clear() = Breadcrumbs.clear()

    @After
    fun clearAgain() = Breadcrumbs.clear()

    @Test
    fun `the last events survive a restart, marked as from before it`() {
        val file = tmp.newFile("tail.json")
        Diag.log("home", "job started")
        Diag.log("home", "the 15:17 event")
        assertTrue(EventTail(file).save())

        Breadcrumbs.clear()
        Diag.log("queue", "after the restart")
        EventTail(file).restore()

        val messages = Breadcrumbs.snapshot().map { it.message }
        assertTrue(messages.toString(), "${Breadcrumbs.BEFORE_RESTART}the 15:17 event" in messages)
        val marked = messages.indexOf("${Breadcrumbs.BEFORE_RESTART}the 15:17 event")
        assertTrue(messages.toString(), messages.indexOf("after the restart") > marked)
    }

    @Test
    fun `only the newest events are kept, and an unchanged tail is not rewritten`() {
        val file = tmp.newFile("tail.json")
        repeat(10) { Diag.log("home", "event $it") }
        val tail = EventTail(file, keep = 3, keptKeep = 3)

        assertTrue(tail.save())
        assertFalse("nothing new, so nothing written", tail.save())

        Breadcrumbs.clear()
        EventTail(file).restore()
        val restored = Breadcrumbs.snapshot().map { it.message }.filter { it.startsWith(Breadcrumbs.BEFORE_RESTART) }
        assertEquals(
            listOf("event 7", "event 8", "event 9").map { Breadcrumbs.BEFORE_RESTART + it },
            restored,
        )
    }

    @Test
    fun `the queue's lines survive a flood of ordinary lines before the restart`() {
        val file = tmp.newFile("tail.json")
        repeat(40) { Diag.log("queue", "dewidebug placed play-now s$it") }
        repeat(2_000) { Diag.log("update", "notice $it") }
        assertTrue(EventTail(file).save())

        Breadcrumbs.clear()
        EventTail(file).restore()

        val restored = Breadcrumbs.snapshot().map { it.message }.filter { it.startsWith(Breadcrumbs.BEFORE_RESTART) }
        assertEquals(40, restored.count { "placed play-now" in it })
        assertEquals(300, restored.count { "notice" in it })
    }

    private class Killed : Error("killed")

    private fun restoredFrom(file: File): List<String> {
        Breadcrumbs.clear()
        EventTail(file).restore()
        return Breadcrumbs.snapshot().map { it.message }
            .filter { it.startsWith(Breadcrumbs.BEFORE_RESTART) }
            .map { it.removePrefix(Breadcrumbs.BEFORE_RESTART) }
    }

    @Test
    fun `an hour of saves adds only the new lines`() {
        val file = tmp.newFile("tail.json")
        repeat(300) { Diag.log("home", "an ordinary line of about this length, number $it") }
        val tail = EventTail(file)
        tail.save()
        val whole = file.length()
        val first = file.readText()

        repeat(SAVES_AN_HOUR) {
            Diag.log("home", "an ordinary line of about this length, number ${300 + it}")
            assertTrue(tail.save())
        }

        val added = file.length() - whole
        println("QUIETLOOPS log file, $SAVES_AN_HOUR saves: whole each time ${SAVES_AN_HOUR * whole} bytes, now $added")
        assertTrue("what was there is untouched", file.readText().startsWith(first))
        assertTrue("$added bytes added", added < SAVES_AN_HOUR * 200L)
        assertEquals(300 + SAVES_AN_HOUR, restoredFrom(file).size)
    }

    @Test
    fun `now and then the file is made short again`() {
        val file = tmp.newFile("tail.json")
        val tail = EventTail(file, keep = 3, keptKeep = 3, tidyAfter = 5)

        repeat(50) {
            Diag.log("home", "event $it")
            tail.save()
            assertTrue("${file.readLines().size} lines", file.readLines().size <= 3 + 5)
        }

        assertTrue(restoredFrom(file).containsAll(listOf("event 47", "event 48", "event 49")))
    }

    @Test
    fun `killed while the file is made short, no line is lost`() {
        val file = tmp.newFile("tail.json")
        var writes = 0
        val tail = EventTail(
            file,
            tidyAfter = 3,
            replace = { at, text ->
                if (++writes > 1) {
                    File(at.parentFile, "${at.name}.next").writeText(text.take(text.length / 2))
                    throw Killed()
                }
                at.writeTextReplacing(text)
            },
        )
        Diag.log("home", "event 0")
        tail.save()
        repeat(3) { Diag.log("home", "event ${it + 1}") }

        assertThrows(Killed::class.java) { tail.save() }

        assertEquals(listOf("event 0", "event 1", "event 2", "event 3"), restoredFrom(file))
        assertTrue("the next start writes it whole", EventTail(file).save())
        assertTrue(restoredFrom(file).any { it.endsWith("event 3") })
    }

    @Test
    fun `a line cut in half at the end costs that line only, and the next start mends the file`() {
        val file = tmp.newFile("tail.json")
        val tail = EventTail(file)
        repeat(3) {
            Diag.log("home", "event $it")
            tail.save()
        }
        file.writeText(file.readText().dropLast(6))

        assertEquals(listOf("event 0", "event 1"), restoredFrom(file))

        assertTrue(EventTail(file).save())
        assertTrue(file.readText(), file.readLines().all { it.startsWith("{") && it.endsWith("}") })
    }

    @Serializable
    private class SavedByTheReleasedApp(val atEpochMs: Long, val tag: String, val message: String)

    private fun writtenByTheReleasedApp(lines: List<Breadcrumbs.Entry>): String =
        Json { ignoreUnknownKeys = true }.encodeToString(
            ListSerializer(SavedByTheReleasedApp.serializer()),
            lines.map { SavedByTheReleasedApp(it.atEpochMs, it.tag, it.message) },
        )

    @Test
    fun `every line the released app wrote is read, whatever is in it`() {
        val file = tmp.newFile("tail.json")
        val odd = listOf("it said \"no\"", "two\nlines", "a \\ and a \t", "🔁 é [1] {2}", "", "[", "null")
        odd.forEach { Diag.log("home", it) }
        repeat(200) { Diag.log("update", "notice $it") }
        val lines = Breadcrumbs.snapshot()
        file.writeText(writtenByTheReleasedApp(lines))

        val restored = restoredFrom(file)

        assertEquals(lines.map { it.message }.sorted(), restored.sorted())
        assertTrue(EventTail(file).save())
        assertTrue("and again once it is written the new way", restoredFrom(file).containsAll(restored))
    }

    @Test
    fun `a file from an older version is read once and then written the new way`() {
        val file = tmp.newFile("tail.json")
        file.writeText(
            """[{"atEpochMs":1000,"tag":"home","message":"event 0"},""" +
                """{"atEpochMs":2000,"tag":"home","message":"event 1"}]""",
        )

        assertEquals(listOf("event 0", "event 1"), restoredFrom(file))
        assertTrue(EventTail(file).save())

        assertTrue(file.readText(), file.readLines().all { it.startsWith("{") })
        assertTrue(restoredFrom(file).any { it.endsWith("event 1") })
    }

    @Test
    fun `a line that shows up behind a newer one is still written`() {
        val file = tmp.newFile("tail.json")
        val newer = Breadcrumbs.Entry(2_000, "home", "the newer line", seq = 2)
        val late = Breadcrumbs.Entry(1_000, "home", "the late line", seq = 1)
        var lines = listOf(newer)
        val tail = EventTail(file, snapshot = { lines })
        tail.save()

        lines = listOf(late, newer)
        assertTrue(tail.save())
        assertFalse("both are there now", tail.save())

        assertEquals(listOf("the late line", "the newer line"), restoredFrom(file))
    }

    @Test
    fun `a rare line is not pushed out by a chatty tag, across many saves`() {
        val file = tmp.newFile("tail.json")
        val tail = EventTail(file)
        Diag.log("trip", "the one trip line")
        repeat(30) { round ->
            repeat(100) { Diag.log("advance", "up next $round.$it") }
            tail.save()
        }

        assertTrue("the one trip line" in restoredFrom(file))
    }

    @Test
    fun `a line that was on disk is cleaned like any other before it leaves the phone`() {
        val file = tmp.newFile("tail.json")
        Diag.log("home", "sent header X-Totum-Token=$TOKEN")
        EventTail(file).save()

        val told = restoredFrom(file).joinToString("\n")
        val redactor = reportRedactorFor("https://home.example.org", TOKEN, prowlarrKey = "", builtInBase = "")

        assertTrue(told, TOKEN in told)
        assertFalse(redactor.redact(told), TOKEN in redactor.redact(told))
    }

    @Test
    fun `a missing or damaged file restores nothing and does not throw`() {
        EventTail(tmp.root.resolve("absent.json")).restore()
        val damaged = tmp.newFile("damaged.json").apply { writeText("{not json") }

        EventTail(damaged).restore()

        assertTrue(Breadcrumbs.snapshot().none { it.message.startsWith(Breadcrumbs.BEFORE_RESTART) })
    }

    private companion object {
        const val SAVES_AN_HOUR = 360
        const val TOKEN = "d3v1ce-t0ken-9f8e7d6c"
    }
}
