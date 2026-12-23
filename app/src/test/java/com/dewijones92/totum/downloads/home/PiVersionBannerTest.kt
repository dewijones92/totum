package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.HomeSeverity
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.data.home.PiRouteMisses
import com.dewijones92.totum.data.home.PiVersionCheck
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PiVersionBannerTest {

    private class Notices : HomeNotices {
        val said = mutableListOf<String>()
        override fun started(title: String) = Unit
        override fun ready(title: String) = Unit
        override fun refused(title: String, why: String) = Unit
        override fun problem(key: String, text: String) { said += "$key: $text" }
        override fun noRoomOnPhone(title: String, needsBytes: Long, hasBytes: Long) = Unit
    }

    private val api = FakeHomeApi()
    private val notices = Notices()
    private val misses = PiRouteMisses()
    private val tokens = OAuthTokens(AccessToken("a"), RefreshToken("r"), 9)

    private fun home(
        scope: CoroutineScope,
        phoneVersion: String?,
        onNewerPi: suspend (AppVersion) -> Unit = {},
    ) = HomeDownloads(
        api,
        PhoneSide({ tokens }, { listOf(PhoneDecoder("avc", 1080, true)) }, { false }, copyOnWifi = { true }),
        FakeDownloadManager(),
        Operations(),
        notices,
        scope,
        Pacing(pollMs = 1),
        phoneVersion = phoneVersion,
        misses = misses,
        onNewerPi = onNewerPi,
    )

    private fun release(version: String) =
        Release(AppVersion.parse(version)!!, "v$version", HttpUrl.of("https://example.org/v$version"), null)

    private fun versionProblems(home: HomeDownloads): List<HomeProblem> =
        home.problems.value.filter { it.key == PiVersionCheck.KEY }

    @Test
    fun `a Pi ten build numbers behind the phone raises the banner through the problems seam`() = runTest {
        api.piVersion = "0.1.640"
        val home = home(backgroundScope, "0.1.650")
        home.refresh("test")
        val found = versionProblems(home).single()
        assertEquals(HomeSeverity.WARNING, found.severity)
        assertTrue(found.text, found.text.startsWith("⚠️") && "0.1.640" in found.text && "0.1.650" in found.text)
    }

    @Test
    fun `a Pi two, or nine, build numbers behind raises nothing`() = runTest {
        api.piVersion = "0.1.640"
        val home = home(backgroundScope, "0.1.642")
        home.refresh("two apart")
        assertTrue(versionProblems(home).isEmpty())
        api.piVersion = "0.1.633"
        home.refresh("nine apart")
        assertTrue(versionProblems(home).isEmpty())
    }

    @Test
    fun `a newer Pi makes the phone find its real update, with no yellow banner or notification`() = runTest {
        var latest = release("0.1.1255")
        var asked = 0
        val updates = AppUpdateCheck("0.1.1255", {
            asked++
            ReleaseLookup.Found(latest)
        })
        api.piVersion = "0.1.1255"
        val home = home(backgroundScope, "0.1.1255") { updates.newerBuildSeen(it, "the Pi") }
        home.refresh("start")
        updates.checkNow("at launch")

        latest = release("0.1.1265")
        api.piVersion = "0.1.1265"
        repeat(3) { home.refresh("the Pi updated itself") }
        runCurrent()

        assertTrue(versionProblems(home).isEmpty())
        assertTrue(notices.said.toString(), notices.said.isEmpty())
        assertEquals(UpdateStatus.OutOfDate(AppVersion.parse("0.1.1255")!!, latest), updates.status.value)
        assertEquals(2, asked)
    }

    @Test
    fun `a phone on the latest release is told nothing when the Pi runs a newer build`() = runTest {
        var asked = 0
        val updates = AppUpdateCheck("0.1.1255", {
            asked++
            ReleaseLookup.Found(release("0.1.1255"))
        })
        api.piVersion = "0.1.1265"
        val home = home(backgroundScope, "0.1.1255") { updates.newerBuildSeen(it, "the Pi") }

        repeat(3) { home.refresh("test") }
        runCurrent()
        misses.record("GET /inbox")
        home.refresh("after a phone call was refused")
        runCurrent()

        assertTrue(home.problems.value.isEmpty())
        assertTrue(updates.status.value is UpdateStatus.UpToDate)
        assertEquals(1, asked)
    }

    @Test
    fun `a Pi that says no version raises nothing`() = runTest {
        api.piVersion = null
        val home = home(backgroundScope, "0.1.642")
        home.refresh("test")
        assertTrue(versionProblems(home).isEmpty())
    }

    @Test
    fun `the banner goes when the Pi is updated and is told once when it appears after the first read`() = runTest {
        api.piVersion = "0.1.650"
        val home = home(backgroundScope, "0.1.650")
        home.refresh("start")
        api.piVersion = "0.1.600"
        home.refresh("later")
        home.refresh("again")
        assertEquals(1, versionProblems(home).size)
        assertEquals(1, notices.said.count { it.startsWith("${PiVersionCheck.KEY}:") })
        api.piVersion = "0.1.650"
        home.refresh("updated")
        assertTrue(versionProblems(home).isEmpty())
    }

    @Test
    fun `it sits beside the Pi's own problems and does not replace them`() = runTest {
        val disk = HomeProblem("disk", HomeSeverity.WARNING, "⚠️ Only 12 GB free on the Pi")
        api.problems = listOf(disk)
        api.piVersion = "0.1.600"
        val home = home(backgroundScope, "0.1.642")
        home.refresh("test")
        assertEquals(listOf("disk", PiVersionCheck.KEY), home.problems.value.map { it.key })
    }

    @Test
    fun `a phone call that got no such route raises the banner though the versions are one apart`() = runTest {
        api.piVersion = "0.1.641"
        val home = home(backgroundScope, "0.1.642")
        home.refresh("start")
        assertTrue(versionProblems(home).isEmpty())

        misses.record("GET /inbox")
        home.refresh("after a phone call was refused")

        val found = versionProblems(home).single()
        assertTrue(found.text, found.text.startsWith("⚠️") && "GET /inbox" in found.text)
        assertTrue(found.text, "0.1.641" in found.text && "0.1.642" in found.text)
        assertEquals(1, notices.said.count { it.startsWith("${PiVersionCheck.KEY}:") })
    }

    @Test
    fun `the banner for a missed route goes when the Pi's version changes`() = runTest {
        api.piVersion = "0.1.641"
        val home = home(backgroundScope, "0.1.642")
        home.refresh("start")
        misses.record("GET /inbox")
        home.refresh("refused")
        assertEquals(1, versionProblems(home).size)

        api.piVersion = "0.1.642"
        home.refresh("the Pi was updated")

        assertTrue(versionProblems(home).isEmpty())
        assertTrue(misses.routes.value.isEmpty())
    }

    @Test
    fun `the decision is logged with both versions and the routes the Pi did not know`() = runTest {
        val lines = mutableListOf<String>()
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "home") lines += message }
        try {
            api.piVersion = "0.1.641"
            val home = home(backgroundScope, "0.1.642")
            home.refresh("start")
            misses.record("GET /inbox")
            home.refresh("refused")
        } finally {
            Diag.sink = before
        }

        val decisions = lines.filter { it.startsWith("Pi version check:") }
        assertEquals(decisions.toString(), 2, decisions.size)
        assertTrue(decisions[0], "phone=0.1.642 pi=0.1.641 routesNotKnownByPi=0 -> no banner" in decisions[0])
        assertTrue(decisions[1], "phone=0.1.642 pi=0.1.641 routesNotKnownByPi=1 -> banner" in decisions[1])
    }
}
