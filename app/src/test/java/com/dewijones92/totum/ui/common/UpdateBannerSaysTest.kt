package com.dewijones92.totum.ui.common

import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.FetchReason
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseApk
import com.dewijones92.totum.data.update.UpdateSize
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.update.UpdateInstall
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateBannerSaysTest {

    private val url = HttpUrl.of("https://example.org")
    private val older = release("0.1.1324")
    private val newest = release("0.1.1352")
    private val status = UpdateStatus.OutOfDate(version("0.1.1300"), newest)

    private fun version(name: String) = AppVersion.parse(name)!!

    private fun release(name: String) = Release(version(name), "v$name", url, null, ReleaseApk(url, 100))

    private fun says(install: UpdateInstall, canFetch: Boolean = true) = updateBannerSays(status, install, canFetch)

    private fun UpdateBannerSays.versionsNamed(): Set<String> =
        lines.flatMap { it.args }.filterIsInstance<String>().filter { AppVersion.parse(it) != null }.toSet()

    @Test
    fun `the banner names the version the installer is fetching, not the newer one GitHub has`() {
        val fetching = FetchReason.entries.flatMap {
            listOf(UpdateInstall.Downloading(older, null, it), UpdateInstall.Downloading(older, 40, it))
        }

        for (install in fetching + UpdateInstall.Failed(older, "why") + UpdateInstall.Refused(older, "why")) {
            assertEquals("$install", setOf("0.1.1324"), says(install).versionsNamed())
        }
    }

    @Test
    fun `an older one ready beside a newer one gives two buttons, each with its own version`() {
        val says = says(UpdateInstall.Ready(older))

        assertEquals(
            listOf(
                BannerButton.Get(newest.version),
                BannerButton.Install(older.version),
                BannerButton.Elsewhere,
            ),
            says.buttons,
        )
        assertEquals(
            listOf(
                BannerLine(R.string.out_of_date_ready, listOf("0.1.1324")),
                BannerLine(R.string.out_of_date_newer, listOf("0.1.1352")),
            ),
            says.lines,
        )
    }

    @Test
    fun `the newest one ready has one button, to install it`() {
        val says = says(UpdateInstall.Ready(newest, allowAsked = true))

        assertEquals(listOf(BannerButton.Install(newest.version)), says.buttons)
        assertEquals(
            listOf(
                BannerLine(R.string.out_of_date_ready, listOf("0.1.1352")),
                BannerLine(R.string.out_of_date_allow),
            ),
            says.lines,
        )
    }

    @Test
    fun `how much smaller it is stands on the folded and the open banner, for that version only`() {
        val size = UpdateSize(newest.version, toFetch = 16_300_000, whole = 54_676_876)
        val shown = updateBannerSays(status, UpdateInstall.Idle, canFetch = true, size = size)
        val another = updateBannerSays(status, UpdateInstall.Idle, canFetch = true, size.copy(version = older.version))

        assertEquals(BannerLine(R.string.out_of_date_smaller, listOf("0.1.1352", 17L, 55L)), shown.lines.last())
        assertEquals(BannerLine(R.string.out_of_date_smaller_brief, listOf("0.1.1352", 17L, 55L)), shown.brief)
        assertEquals(says(UpdateInstall.Idle), another)
    }

    @Test
    fun `asking GitHub is said and can be cancelled`() {
        assertEquals(
            UpdateBannerSays(listOf(BannerLine(R.string.out_of_date_checking)), listOf(BannerButton.Cancel)),
            says(UpdateInstall.Checking(older)),
        )
    }

    @Test
    fun `the banner says when GitHub did not answer and when an older one is finished first`() {
        fun second(reason: FetchReason) = says(UpdateInstall.Downloading(older, 1, reason)).lines.drop(1).map { it.id }

        assertEquals(emptyList<Int>(), second(FetchReason.NEWEST))
        assertEquals(listOf(R.string.out_of_date_known_only), second(FetchReason.NEWEST_KNOWN))
        assertEquals(listOf(R.string.out_of_date_finishing), second(FetchReason.FINISHING))
    }

    @Test
    fun `a failure keeps the one in hand as the second choice, by its version`() {
        val says = says(UpdateInstall.Failed(newest, "network error", inHand = older))

        assertEquals(
            listOf(BannerButton.Retry, BannerButton.Install(older.version), BannerButton.Elsewhere),
            says.buttons,
        )
        assertEquals(setOf("0.1.1352", "0.1.1324"), says.versionsNamed())
    }

    @Test
    fun `when the newest has nothing to download no button claims to try again, and the one in hand stays`() {
        val why = "the release has no totum.apk to download"

        assertEquals(
            listOf(BannerButton.Update, BannerButton.Install(older.version)),
            says(UpdateInstall.Failed(newest, why, inHand = older), canFetch = false).buttons,
        )
        assertEquals(
            listOf(BannerButton.Update),
            says(UpdateInstall.Refused(newest, why), canFetch = false).buttons,
        )
    }

    @Test
    fun `folded, the banner's one line goes with its first button`() {
        fun brief(install: UpdateInstall) = says(install).let { it.brief.id to it.buttons.first() }

        assertEquals(R.string.out_of_date_title to BannerButton.Download, brief(UpdateInstall.Idle))
        assertEquals(
            R.string.out_of_date_ready_brief to BannerButton.Install(newest.version),
            brief(UpdateInstall.Ready(newest)),
        )
        assertEquals(
            R.string.out_of_date_newer to BannerButton.Get(newest.version),
            brief(UpdateInstall.Ready(older)),
        )
        assertEquals(
            R.string.out_of_date_failed_brief to BannerButton.Retry,
            brief(UpdateInstall.Failed(newest, "network error")),
        )
        assertEquals(
            R.string.out_of_date_refused_brief to BannerButton.Retry,
            brief(UpdateInstall.Refused(newest, "it is bad")),
        )
    }

    @Test
    fun `with nothing started the newest is offered, or the old Update button where it cannot be fetched here`() {
        assertEquals(listOf(BannerButton.Download, BannerButton.Elsewhere), says(UpdateInstall.Idle).buttons)
        assertEquals(listOf(BannerButton.Update), says(UpdateInstall.Idle, canFetch = false).buttons)
        assertEquals(setOf("0.1.1300", "0.1.1352"), says(UpdateInstall.Idle).versionsNamed())
    }
}
