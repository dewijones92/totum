package com.dewijones92.totum.update

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.NewsLookup
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.data.update.ReleaseSource
import com.dewijones92.totum.data.update.WhatsNewLists
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneOffset

class WhatsNewTest {

    @get:Rule
    val folder = TemporaryFolder()

    private class Seen(override var value: String?) : LastSeenVersion

    private var network: (String) -> FetchResult = { FetchResult.Success(list(change("A clock", 30))) }
    private var notes: ReleaseLookup = ReleaseLookup.Unavailable("no network")
    private val asked = mutableListOf<String>()

    private fun change(title: String, version: Int, noticeable: Boolean = true) =
        """{"number":1,"in":"0.1.$version","merged":"2026-12-30T10:00:00Z","kind":"feat","title":"feat: $title",""" +
            """"noticeable":$noticeable}"""

    private fun list(vararg changes: String, version: Int = 30) =
        """{"format":1,"version":"0.1.$version","changes":[${changes.joinToString(",")}]}"""

    private fun whatsNew(seen: Seen, installed: String = "0.1.30", fresh: Boolean = false) = WhatsNew(
        installed,
        object : ReleaseSource {
            override suspend fun latest() = notes
            override suspend fun byTag(tag: String) = notes
        },
        WhatsNewLists(
            HttpTextFetcher { url -> asked.add(url.value).let { network(url.value) } },
            File(folder.root, "whats-new.json"),
        ),
        seen,
        zone = { ZoneOffset.UTC },
    ) { fresh }

    private val notesOfTheRelease = ReleaseLookup.Found(
        Release(
            version = checkNotNull(AppVersion.parse("0.1.30")),
            tag = "v0.1.30",
            page = HttpUrl.of("https://example.org/v0.1.30"),
            publishedAt = null,
            notes = "## What's new\n- fix: a fault",
        ),
    )

    private fun WhatsNew.titles() = card.value?.news?.told?.map { it.title }

    @Test
    fun `the card tells everything since the version this phone had, and only once`() = runTest {
        network = { FetchResult.Success(list(change("a", 30), change("b", 27), change("c", 20))) }
        val seen = Seen("0.1.20")
        val first = whatsNew(seen)
        first.load()
        assertEquals(listOf("✨ a", "✨ b"), first.titles())
        first.dismiss()
        assertEquals("0.1.30", seen.value)
        assertNull(whatsNew(seen).apply { load() }.card.value)
    }

    @Test
    fun `a first start and an update that nobody notices show no card, and are not asked about again`() = runTest {
        val new = Seen(null)
        assertNull(whatsNew(new, fresh = true).apply { load() }.card.value)
        assertEquals("0.1.30" to 0, new.value to asked.size)

        network = { FetchResult.Success(list(change("a", 30, noticeable = false))) }
        val updated = Seen("0.1.29")
        assertNull(whatsNew(updated).apply { load() }.card.value)
        assertEquals("0.1.30", updated.value)
    }

    @Test
    fun `a release without a list tells the lines of its notes`() = runTest {
        notes = notesOfTheRelease
        for (none in listOf(FetchResult.Failure("HTTP 404", httpStatus = 404), FetchResult.Success("<html>"))) {
            network = { none }
            assertEquals(listOf("🐛 a fault"), whatsNew(Seen("0.1.29")).apply { load() }.titles())
        }
    }

    @Test
    fun `a list that did not come this time is not replaced by the notes, and the next start tells it all`() = runTest {
        notes = notesOfTheRelease
        val seen = Seen("0.1.20")
        for (passing in listOf(FetchResult.Failure("timeout"), FetchResult.Failure("HTTP 503", httpStatus = 503))) {
            network = { passing }
            assertNull(whatsNew(seen).apply { load() }.card.value)
            assertEquals("0.1.20", seen.value)
        }
        network = { FetchResult.Success(list(change("a", 30), change("b", 27))) }
        assertEquals(listOf("✨ a", "✨ b"), whatsNew(seen).apply { load() }.titles())
    }

    @Test
    fun `with no network there is no card, and the next start asks again`() = runTest {
        network = { FetchResult.Failure("no network") }
        val seen = Seen("0.1.29")
        assertNull(whatsNew(seen).apply { load() }.card.value)
        assertEquals("0.1.29" to 1, seen.value to asked.size)

        network = { FetchResult.Success(list(change("A clock", 30))) }
        assertEquals(listOf("✨ A clock"), whatsNew(seen).apply { load() }.titles())
        assertEquals(2, asked.size)
    }

    @Test
    fun `the page shows this version's list again without asking for it twice`() = runTest {
        whatsNew(Seen("0.1.29")).load()
        network = { FetchResult.Failure("no network") }
        val later = whatsNew(Seen("0.1.30"))
        later.openPage { it() }
        assertEquals(WhatsNewPage(later.page.value.changes), later.page.value)
        assertEquals(listOf("✨ A clock"), later.page.value.changes?.map { it.title })
        assertEquals(1, asked.size)
    }

    @Test
    fun `offline the page shows the older list and says why, and a second try can succeed`() = runTest {
        whatsNew(Seen("0.1.29")).load()
        network = { FetchResult.Failure("no network") }
        val updated = whatsNew(Seen("0.1.30"), installed = "0.1.31")
        updated.openPage { it() }
        assertEquals("no network", updated.page.value.trouble)
        assertEquals(listOf("✨ A clock"), updated.page.value.changes?.map { it.title })

        network = { FetchResult.Success(list(change("a bell", 31), version = 31)) }
        updated.openPage { it() }
        assertNull(updated.page.value.trouble)
        assertEquals(listOf("✨ a bell"), updated.page.value.changes?.map { it.title })
    }

    @Test
    fun `once the card has fetched the list, the page no longer says that it did not come`() = runTest {
        val whatsNew = whatsNew(Seen("0.1.29"))
        whatsNew.openPage { NewsLookup.Unavailable("a slow network", forGood = false) }
        assertEquals("a slow network", whatsNew.page.value.trouble)
        whatsNew.load()
        assertNull(whatsNew.page.value.trouble)

        whatsNew.openPage { fail("the list is here already").let { NewsLookup.Unavailable("", forGood = false) } }
        assertNull(whatsNew.page.value.trouble)
    }

    @Test
    fun `when the card fetches the list first, the page's own fetch may fail without a word`() = runTest {
        val whatsNew = whatsNew(Seen("0.1.29"))
        whatsNew.openPage { whatsNew.load().let { NewsLookup.Unavailable("too late", forGood = false) } }
        assertEquals(listOf("✨ A clock"), whatsNew.page.value.changes?.map { it.title })
        assertNull(whatsNew.page.value.trouble)
    }

    @Test
    fun `cancelling from the strip ends the asking, and the page says so`() = runTest {
        val whatsNew = whatsNew(Seen("0.1.30"))
        try {
            whatsNew.openPage { throw CancellationException("cancelled from the strip") }
            fail("the cancel was swallowed")
        } catch (_: CancellationException) {
            assertFalse(whatsNew.page.value.asking)
            assertEquals("it was stopped before it was done", whatsNew.page.value.trouble)
        }
    }

    @Test
    fun `a build without a version of its own asks for nothing`() = runTest {
        val here = whatsNew(Seen(null), installed = "0.1.0-dev")
        here.load()
        here.openPage { NewsLookup.Unavailable("nobody may ask", forGood = false) }
        assertTrue(asked.isEmpty())
        assertFalse(here.page.value.asking)
    }
}
