package com.dewijones92.totum.data.update

import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

class NewChangeTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val installed = checkNotNull(AppVersion.parse("0.1.30"))

    private fun change(
        title: String,
        version: Int = 30,
        merged: String = "2026-12-30T10:00:00Z",
        kind: String = "feat",
        more: String = "",
    ) = """{"number":1,"in":"0.1.$version","merged":"$merged","kind":"$kind","title":"$title","noticeable":true$more}"""

    private fun told(title: String, more: String = "") = change(title, more = WORDS + more)

    private fun list(vararg changes: String) = """{"format":1,"changes":[${changes.joinToString(",")}]}"""

    private fun read(vararg changes: String) = checkNotNull(newsListFrom(list(*changes))).changes

    private fun titles(since: NewSince) = since.told.map { it.title }

    private fun List<NewChange>.since(lastSeen: String?, most: Int = 8) =
        newSince(lastSeen?.let(AppVersion::parse), installed, ZoneOffset.UTC, most)

    @Test
    fun `a change in plain words keeps them, and one without shows its title as before`() {
        val (clock, fault) = read(told("A clock"), change("fix(queue): a fault", kind = "fix"))
        assertEquals("✨ A clock", clock.title)
        assertEquals(PlainWords("A big clock.", "No clock.", "To see it.", listOf("Open it."), "Set it."), clock.words)
        assertEquals("🐛 Queue: a fault", fault.title)
        assertNull(fault.words)
    }

    @Test
    fun `everything since the version the phone had is new, whichever versions were skipped`() {
        val changes = read(change("a", 30), change("b", 28), change("c", 25), change("d", 24), change("later", 31))
        assertEquals(listOf("• a", "• b", "• c"), titles(changes.since("0.1.24")))
        assertEquals(listOf("• a"), titles(changes.since(null)))
        assertEquals(emptyList<String>(), titles(changes.since("0.1.30")))
    }

    @Test
    fun `the newest day comes first, and within a day what is new before what is repaired`() {
        val changes = read(
            change("fix: late", merged = "2026-12-30T20:00:00Z", kind = "fix"),
            change("feat: early", merged = "2026-12-30T01:00:00Z"),
            change("feat: noon", merged = "2026-12-30T12:00:00Z"),
            change("feat: the day before", merged = "2026-12-29T23:00:00Z"),
        )
        assertEquals(listOf("✨ noon", "✨ early", "🐛 late", "✨ the day before"), titles(changes.since("0.1.1")))
        assertEquals(
            listOf(LocalDate.of(2026, 12, 30) to 3, LocalDate.of(2026, 12, 29) to 1),
            changes.byDay(ZoneOffset.UTC).map { (day, those) -> day to those.size },
        )
    }

    @Test
    fun `the card tells a few, says how many more there are, and counts what nobody notices`() {
        val quiet = change("docs: notes", kind = "docs").replace("\"noticeable\":true", "\"noticeable\":false")
        val since = read(quiet, *Array(5) { change("feat: number $it") }).since("0.1.1", most = 3)
        assertEquals(Triple(3, 2, 1), Triple(since.told.size, since.more, since.unnoticed))
        assertEquals(0, read(change("feat: one")).since("0.1.1").more)
    }

    @Test
    fun `text is plain, on one line, and cut when it is far too long`() {
        val (turned, long) = read(told("A\\n b\\u202e\\u0007 c 👨‍👩‍👧"), told("x".repeat(5_000)))
        assertEquals("✨ A b c 👨‍👩‍👧", turned.title)
        assertEquals(203, long.title.length)
        assertTrue(long.title.endsWith("…"))
    }

    @Test
    fun `an entry that cannot be read is left out, and the rest stays`() {
        val broken = listOf("7", "null", "{}", change("x").replace("0.1.30", "next"), change("x", merged = "soon"))
        val later = told("A clock", ""","later":{"a":1}""")
        assertEquals(listOf("✨ A clock"), read(*broken.toTypedArray(), later).map { it.title })
        assertFalse(read("""{"title":"x","in":"0.1.3","merged":"2026-12-30T10:00:00Z"}""").single().noticeable)
    }

    @Test
    fun `a list says of which release it is, and one that does not is still read`() {
        val named = list(change("feat: one")).replace("\"format\":1", "\"format\":1,\"version\":\"0.1.30\"")
        assertEquals(installed, newsListFrom(named)?.version)
        assertEquals(NewsList(null, emptyList()), newsListFrom(list()))
    }

    @Test
    fun `the notes of a release without a list still say what changed, all of it new`() {
        val notes = "Install it.\n\n## What's new\n- feat(clock): a clock\n- fix: a fault\n"
        val since = changesFromNotes(notes, installed).since("0.1.20")
        assertEquals(listOf("✨ Clock: a clock", "🐛 a fault"), titles(since))
        assertEquals(emptyList<NewChange>(), changesFromNotes(null, installed))
    }

    @Test
    fun `something else than a list is no list`() {
        val others = listOf("""{"format":2,"changes":[]}""", """{"format":1}""", """{"changes":[]}""")
        for (text in others + listOf("", "<html>", "[]", "null")) {
            assertNull(text, newsListFrom(text))
        }
    }

    @Test
    fun `the list of a release is asked from that release, and kept for when there is no network`() = runTest {
        val asked = mutableListOf<String>()
        var answer: FetchResult = FetchResult.Success(list(told("A clock")))
        val file = File(folder.root, "news/whats-new.json")
        val fetcher = HttpTextFetcher {
            asked += it.value
            answer
        }
        val lists = WhatsNewLists(fetcher, file, "o/r")
        assertNull(lists.kept())

        assertEquals("✨ A clock", (lists.of(installed) as NewsLookup.Found).list.changes.single().title)
        assertEquals(listOf("https://github.com/o/r/releases/download/v0.1.30/whats-new.json"), asked)

        val bad = listOf(
            FetchResult.Failure("no network") to false,
            FetchResult.Failure("HTTP 503", httpStatus = 503) to false,
            FetchResult.Failure("HTTP 404", httpStatus = 404) to true,
            FetchResult.Success("<html>") to true,
        )
        for ((given, forGood) in bad) {
            answer = given
            assertEquals(forGood, (lists.of(installed) as NewsLookup.Unavailable).forGood)
            assertEquals("✨ A clock", lists.kept()?.changes?.single()?.title)
        }
        assertEquals(listOf("whats-new.json"), file.parentFile.list()?.toList())
    }

    @Test
    fun `a kept list that was damaged is no list`() = runTest {
        val file = folder.newFile().apply { writeText("""{"format":1,"chan""") }
        assertNull(WhatsNewLists(HttpTextFetcher { FetchResult.Failure("no") }, file).kept())
    }

    private companion object {
        const val WORDS = ""","now":"A big clock.","before":"No clock.","why":"To see it."""" +
            ""","steps":["Open it."],"tryThis":"Set it.""""
    }
}
