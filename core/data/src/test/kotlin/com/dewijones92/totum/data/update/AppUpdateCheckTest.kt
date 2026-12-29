package com.dewijones92.totum.data.update

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdateCheckTest {

    private fun release(tag: String) = Release(
        version = AppVersion.parse(tag)!!,
        tag = tag,
        page = HttpUrl.of("https://github.com/dewijones92/totum/releases/tag/$tag"),
        publishedAt = "2026-10-12T10:00:00Z",
    )

    @Test
    fun `versions compare as numbers, not text`() {
        assertTrue(AppVersion.parse("0.1.99")!! < AppVersion.parse("0.1.100")!!)
        assertTrue(AppVersion.parse("v0.1.603")!! > AppVersion.parse("0.1.602")!!)
        assertEquals(0, AppVersion.parse("v0.1.603")!!.compareTo(AppVersion.parse("0.1.603")!!))
        assertEquals("0.1.603", AppVersion.parse("v0.1.603").toString())
    }

    @Test
    fun `a build CI did not number is not a version`() {
        assertNull(AppVersion.parse("0.1.0-dev"))
        assertNull(AppVersion.parse(""))
        assertNull(AppVersion.parse("latest"))
    }

    @Test
    fun `an older install is out of date`() = runTest {
        val check = AppUpdateCheck("0.1.602", { ReleaseLookup.Found(release("v0.1.603")) })

        val status = check.checkNow("test")

        assertEquals(UpdateStatus.OutOfDate(AppVersion.parse("0.1.602")!!, release("v0.1.603")), status)
        assertEquals(status, check.status.value)
    }

    @Test
    fun `the latest install, or a newer one, is up to date`() = runTest {
        val latest = { ReleaseLookup.Found(release("v0.1.603")) }

        assertTrue(AppUpdateCheck("0.1.603", latest).checkNow("test") is UpdateStatus.UpToDate)
        assertTrue(AppUpdateCheck("0.1.604", latest).checkNow("test") is UpdateStatus.UpToDate)
    }

    @Test
    fun `a dev build never asks GitHub`() = runTest {
        var asked = 0
        val check = AppUpdateCheck("0.1.0-dev", {
            asked++
            ReleaseLookup.Found(release("v0.1.603"))
        })

        assertEquals(UpdateStatus.NotApplicable("0.1.0-dev"), check.checkNow("test"))
        assertEquals(0, asked)
    }

    @Test
    fun `a failed lookup keeps the last verdict`() = runTest {
        var answer: ReleaseLookup = ReleaseLookup.Found(release("v0.1.603"))
        val check = AppUpdateCheck("0.1.602", { answer })
        val outOfDate = check.checkNow("first")

        answer = ReleaseLookup.Unavailable("offline")

        assertEquals(outOfDate, check.checkNow("second"))
        assertEquals("offline", check.diagnostics()["update.lastProblem"])
    }

    @Test
    fun `a failed first lookup is unknown`() = runTest {
        val check = AppUpdateCheck("0.1.602", { ReleaseLookup.Unavailable("offline") })

        assertEquals(UpdateStatus.Unknown(AppVersion.parse("0.1.602")!!, "offline"), check.checkNow("test"))
    }

    @Test
    fun `a newer build seen elsewhere asks GitHub and finds the update`() = runTest {
        var latest = release("v0.1.1255")
        val check = AppUpdateCheck("0.1.1255", { ReleaseLookup.Found(latest) })
        check.checkNow("at launch")
        latest = release("v0.1.1265")

        check.newerBuildSeen(AppVersion.parse("0.1.1265")!!, "the Pi")

        assertEquals(UpdateStatus.OutOfDate(AppVersion.parse("0.1.1255")!!, latest), check.status.value)
    }

    @Test
    fun `a newer build seen elsewhere is no update until it is GitHub's latest release`() = runTest {
        val check = AppUpdateCheck("0.1.1255", { ReleaseLookup.Found(release("v0.1.1255")) })

        check.newerBuildSeen(AppVersion.parse("0.1.1260")!!, "the Pi")

        assertTrue(check.status.value is UpdateStatus.UpToDate)
    }

    @Test
    fun `a build GitHub already told us about is not asked for again`() = runTest {
        var asked = 0
        val check = AppUpdateCheck("0.1.1255", {
            asked++
            ReleaseLookup.Found(release("v0.1.1265"))
        })
        check.checkNow("at launch")

        check.newerBuildSeen(AppVersion.parse("0.1.1265")!!, "the Pi")

        assertEquals(1, asked)
    }

    @Test
    fun `the report says whether the build was out of date`() = runTest {
        val check = AppUpdateCheck("0.1.602", { ReleaseLookup.Found(release("v0.1.603")) }, now = { 42L })
        check.checkNow("test")

        val report = check.diagnostics()

        assertEquals("0.1.602", report["update.installed"])
        assertTrue(report["update.status"]!!.startsWith("OUT OF DATE: v0.1.603 is out"))
        assertEquals("42", report["update.checkedAtMs"])
    }

    @Test
    fun `an answer that arrives after a later check's answer is ignored`() = runTest {
        val slow = CompletableDeferred<ReleaseLookup>()
        var asked = 0
        val check = AppUpdateCheck("0.1.602", {
            if (asked++ == 0) slow.await() else ReleaseLookup.Found(release("v0.1.610"))
        })
        val first = async { check.lookUp("the slow one") }
        runCurrent()
        check.checkNow("the later one")

        slow.complete(ReleaseLookup.Found(release("v0.1.605")))

        val newest = UpdateStatus.OutOfDate(AppVersion.parse("0.1.602")!!, release("v0.1.610"))
        assertEquals(Checked(newest, null), first.await())
        assertEquals(newest, check.status.value)
    }

    @Test
    fun `a failure that arrives after a later check's answer changes nothing`() = runTest {
        val slow = CompletableDeferred<ReleaseLookup>()
        var asked = 0
        val check = AppUpdateCheck("0.1.602", {
            if (asked++ == 0) slow.await() else ReleaseLookup.Found(release("v0.1.610"))
        })
        val first = async { check.lookUp("the slow one") }
        runCurrent()
        check.checkNow("the later one")

        slow.complete(ReleaseLookup.Unavailable("timed out"))

        assertNull(first.await().problem)
        assertEquals("none", check.diagnostics()["update.lastProblem"])
    }

    @Test
    fun `a late answer still counts when only a failure came after it`() = runTest {
        val slow = CompletableDeferred<ReleaseLookup>()
        var asked = 0
        val check = AppUpdateCheck("0.1.602", {
            if (asked++ == 0) slow.await() else ReleaseLookup.Unavailable("offline")
        })
        val first = async { check.lookUp("the slow one") }
        runCurrent()
        check.checkNow("the one that failed")

        slow.complete(ReleaseLookup.Found(release("v0.1.605")))

        assertEquals(AppVersion.parse("0.1.605"), first.await().status.latestKnown)
        assertEquals("none", check.diagnostics()["update.lastProblem"])
    }

    @Test
    fun `a lookup says whether GitHub answered`() = runTest {
        var answer: ReleaseLookup = ReleaseLookup.Found(release("v0.1.603"))
        val check = AppUpdateCheck("0.1.602", { answer })
        assertNull(check.lookUp("first").problem)

        answer = ReleaseLookup.Unavailable("rate limited (http 403)")

        assertEquals("rate limited (http 403)", check.lookUp("second").problem)
    }

    @Test
    fun `coming to the front asks again only once the last answer is a quarter of an hour old`() = runTest {
        var clock = 0L
        var asked = 0
        val check = AppUpdateCheck(
            "0.1.602",
            {
                asked++
                ReleaseLookup.Found(release("v0.1.603"))
            },
            now = { clock },
        )
        check.checkAtTheFront()
        assertEquals("the check at launch comes first", 0, asked)
        check.checkNow("at launch")

        clock = 14.minutes.inWholeMilliseconds
        check.checkAtTheFront()
        assertEquals(1, asked)

        clock = 15.minutes.inWholeMilliseconds
        check.checkAtTheFront()
        assertEquals(2, asked)
    }

    @Test
    fun `coming to the front after a failed check waits five minutes, so an hour of failures stays few`() = runTest {
        var clock = 0L
        var asked = 0
        val check = AppUpdateCheck(
            "0.1.602",
            {
                asked++
                ReleaseLookup.Unavailable("offline")
            },
            now = { clock },
        )
        check.checkNow("at launch")

        repeat(60) {
            clock += 1.minutes.inWholeMilliseconds
            check.checkAtTheFront()
        }

        assertEquals(13, asked)
    }

    /** What GitHub's page of the latest release leads to is [tag]; the full answer is counted. */
    private class Glanced(var tag: String?, private val answer: (String) -> ReleaseLookup) : ReleaseSource {
        var glances = 0
        var asked = 0
        override suspend fun latest(): ReleaseLookup = answer(tag ?: "v0.1.603").also { asked++ }
        override suspend fun newestTag(): String? = tag.also { glances++ }
    }

    @Test
    fun `while Totum is on the screen a new release is seen within five minutes, and GitHub is asked once for it`() =
        runTest {
            val source = Glanced("v0.1.603") { ReleaseLookup.Found(release(it)) }
            val check = AppUpdateCheck("0.1.603", source, now = { testScheduler.currentTime })
            check.checkNow("at launch")
            backgroundScope.launch { check.watchAtTheFront(5.minutes) }

            advanceTimeBy(1.hours)
            assertEquals("an hour with nothing new is one full answer", 1, source.asked)
            assertTrue("glances=${source.glances}", source.glances in 11..13)

            source.tag = "v0.1.604"
            advanceTimeBy(5.minutes)
            runCurrent()

            assertEquals(release("v0.1.604"), (check.status.value as UpdateStatus.OutOfDate).latest)
            assertEquals(2, source.asked)
        }

    @Test
    fun `when the glance gives nothing the old way is used, with its limits`() = runTest {
        val source = Glanced(null) { ReleaseLookup.Found(release(it)) }
        val check = AppUpdateCheck("0.1.602", source, now = { testScheduler.currentTime })
        check.checkNow("at launch")
        backgroundScope.launch { check.watchAtTheFront(5.minutes) }

        advanceTimeBy(1.hours)

        assertEquals("one at launch and one each fifteen minutes", 1 + 3, source.asked)
    }

    @Test
    fun `the newest tag is read from where the page of the latest release leads`() = runTest {
        var asked: HttpUrl? = null
        val source = GitHubLatestRelease(
            { FetchResult.Failure("not asked") },
            leadsTo = { page ->
                asked = page
                HttpUrl.of("https://github.com/dewijones92/totum/releases/tag/v0.1.604")
            },
        )

        assertEquals("v0.1.604", source.newestTag())
        assertEquals("https://github.com/dewijones92/totum/releases/latest", asked?.value)
        val login = GitHubLatestRelease({ error("not asked") }, leadsTo = { HttpUrl.of("https://github.com/login") })
        assertNull(login.newestTag())
    }

    @Test
    fun `where a page leads is read without going there`() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse(code = 302, headers = headersOf("Location", "https://example.org/tag/v1")))
            server.enqueue(MockResponse(body = "a page of its own"))
            server.start()
            val page = HttpUrl.of(server.url("/latest").toString())
            val leadsTo = leadsTo(OkHttpClient())

            assertEquals("https://example.org/tag/v1", leadsTo(page)?.value)
            assertNull(leadsTo(page))
            assertEquals(listOf("HEAD", "HEAD"), List(2) { server.takeRequest().method })
        }
    }

    @Test
    fun `a dev build coming to the front never asks GitHub`() = runTest {
        var asked = 0
        val check = AppUpdateCheck("0.1.0-dev", {
            asked++
            ReleaseLookup.Found(release("v0.1.603"))
        })
        check.checkNow("at launch")

        check.checkAtTheFront()

        assertEquals(0, asked)
    }

    @Test
    fun `reads the tag and page from GitHub's latest release`() = runTest {
        var requested: HttpUrl? = null
        val body = """
            {"tag_name": "v0.1.603",
             "html_url": "https://github.com/dewijones92/totum/releases/tag/v0.1.603",
             "published_at": "2026-10-12T10:00:00Z", "assets": []}
        """.trimIndent()
        val source = GitHubLatestRelease({ url ->
            requested = url
            FetchResult.Success(body)
        })

        assertEquals(ReleaseLookup.Found(release("v0.1.603")), source.latest())
        assertEquals("https://api.github.com/repos/dewijones92/totum/releases/latest", requested?.value)
    }

    @Test
    fun `a GitHub failure or an odd reply is unavailable`() = runTest {
        val failed = GitHubLatestRelease({ FetchResult.Failure("rate limited", 403) }).latest()
        val odd = GitHubLatestRelease({ FetchResult.Success("""{"tag_name":"nightly"}""") }).latest()

        assertTrue(failed is ReleaseLookup.Unavailable && failed.detail.contains("403"))
        assertTrue(odd is ReleaseLookup.Unavailable)
    }
}
