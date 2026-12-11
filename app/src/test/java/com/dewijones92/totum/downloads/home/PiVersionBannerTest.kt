package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.HomeSeverity
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.data.home.PiVersionCheck
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    private val tokens = OAuthTokens(AccessToken("a"), RefreshToken("r"), 9)

    private fun home(scope: CoroutineScope, phoneVersion: String?) = HomeDownloads(
        api,
        PhoneSide({ tokens }, { listOf(PhoneDecoder("avc", 1080, true)) }, { false }, copyOnWifi = { true }),
        FakeDownloadManager(),
        Operations(),
        notices,
        scope,
        Pacing(pollMs = 1),
        phoneVersion = phoneVersion,
    )

    private fun versionProblems(home: HomeDownloads): List<HomeProblem> =
        home.problems.value.filter { it.key == PiVersionCheck.KEY }

    @Test
    fun `a Pi two releases behind the phone raises the banner through the problems seam`() = runTest {
        api.piVersion = "0.1.640"
        val home = home(backgroundScope, "0.1.642")
        home.refresh("test")
        val found = versionProblems(home).single()
        assertEquals(HomeSeverity.WARNING, found.severity)
        assertTrue(found.text, found.text.startsWith("⚠️") && "0.1.640" in found.text && "0.1.642" in found.text)
    }

    @Test
    fun `a Pi one release behind raises nothing`() = runTest {
        api.piVersion = "0.1.641"
        val home = home(backgroundScope, "0.1.642")
        home.refresh("test")
        assertTrue(versionProblems(home).isEmpty())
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
        api.piVersion = "0.1.642"
        val home = home(backgroundScope, "0.1.642")
        home.refresh("start")
        api.piVersion = "0.1.600"
        home.refresh("later")
        home.refresh("again")
        assertEquals(1, versionProblems(home).size)
        assertEquals(1, notices.said.count { it.startsWith("${PiVersionCheck.KEY}:") })
        api.piVersion = "0.1.642"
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
}
