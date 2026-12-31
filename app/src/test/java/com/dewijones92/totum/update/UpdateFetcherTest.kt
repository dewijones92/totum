package com.dewijones92.totum.update

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.update.ApkVerdict
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.FetchReason
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseApk
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.data.update.ReleasedApp
import com.dewijones92.totum.data.update.UpdateDownload
import com.dewijones92.totum.data.update.UpdateFiles
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateFetcherTest {

    @get:Rule
    val temp = TemporaryFolder()

    private class News : UpdateNews {
        val said = mutableListOf<String>()
        override fun downloading(release: Release, percent: Int) = Unit
        override fun ready(release: Release) { said += "ready ${release.tag}" }
        override fun refused(release: Release, why: String) { said += "refused ${release.tag}" }
        override fun failed(release: Release, why: String) { said += "failed ${release.tag}" }
        override fun stopped() { said += "stopped" }
        override fun why(reason: FetchReason): String? = reason.name.takeIf { reason != FetchReason.NEWEST }
    }

    private val news = News()
    private val operations = Operations()
    private val fetched = mutableListOf<String>()
    private val files by lazy {
        UpdateFiles({ temp.root }) { file, _ ->
            when (file.readText()) {
                BAD -> ApkVerdict.Refused("it is bad")
                NEWER -> ApkVerdict.BeingReplaced("0.1.1325")
                else -> ApkVerdict.Genuine
            }
        }
    }
    private var github: suspend () -> ReleaseLookup = { ReleaseLookup.Found(release(1324)) }
    private var server: suspend FlowCollector<DownloadState>.(File) -> Unit = { target ->
        target.writeText("whole")
        emit(DownloadState.Downloaded(target.path))
    }
    private val check = AppUpdateCheck("0.1.1300", { github() })

    private fun release(build: Int) = Release(
        AppVersion.parse("0.1.$build")!!,
        "v0.1.$build",
        HttpUrl.of("https://example.org/v0.1.$build"),
        null,
        ReleaseApk(HttpUrl.of("https://example.org/v0.1.$build/totum.apk"), SIZE),
    )

    private fun browser(build: Int) =
        release(build).copy(tag = "browser", app = checkNotNull(ReleasedApp.browserFor(listOf("arm64-v8a"))))

    private fun url(build: Int) = "https://example.org/v0.1.$build/totum.apk"

    private fun newestIs(build: Int) {
        github = { ReleaseLookup.Found(release(build)) }
    }

    private fun TestScope.fetcher() = UpdateFetcher(
        check,
        files,
        UpdateDownload { _, item, target ->
            flow {
                fetched += item.item.mediaUrl!!.value
                server(target)
            }
        },
        operations,
        news,
        backgroundScope,
        disk = StandardTestDispatcher(testScheduler),
        clock = { testScheduler.currentTime },
    )

    private suspend fun TestScope.fetcherKnowing(build: Int): UpdateFetcher {
        newestIs(build)
        check.checkNow("at launch")
        return fetcher().also { runCurrent() }
    }

    private suspend fun TestScope.fetcherWithInHand(build: Int): UpdateFetcher =
        fetcherKnowing(build).also {
            it.start()
            runCurrent()
            assertEquals(UpdateInstall.Ready(release(build)), it.state.value)
            fetched.clear()
        }

    private fun part(build: Int, bytes: Int) {
        files.remember(release(build))
        File(temp.root, "totum-0.1.$build.apk.part").writeBytes(ByteArray(bytes))
    }

    private fun onDisk(build: Int) = files.apkOf(release(build)).isFile

    @Test
    fun `a tap fetches the release that is newest at the tap, not the one known before`() = runTest {
        val fetcher = fetcherKnowing(1324)
        newestIs(1352)

        fetcher.start()
        assertEquals(release(1324), (check.status.value as UpdateStatus.OutOfDate).latest)
        runCurrent()

        assertEquals(listOf(url(1352)), fetched)
        assertEquals(UpdateInstall.Ready(release(1352)), fetcher.state.value)
        val tap = fetcher.diagnostics().getValue("update.lastTap")
        assertTrue(tap, "known before the tap: v0.1.1324" in tap && "fetching v0.1.1352" in tap)
    }

    @Test
    fun `while GitHub is asked the state says so, and no answer in eight seconds fetches the one known`() = runTest {
        val fetcher = fetcherKnowing(1324)
        val answer = CompletableDeferred<ReleaseLookup>()
        github = { answer.await() }
        val transfer = CompletableDeferred<Unit>()
        server = { transfer.await() }

        fetcher.start()
        advanceTimeBy(7_999)
        assertEquals(UpdateInstall.Checking(), fetcher.state.value)
        assertEquals(emptyList<String>(), fetched)
        advanceTimeBy(2)
        runCurrent()

        val downloading = UpdateInstall.Downloading(release(1324), null, FetchReason.NEWEST_KNOWN)
        assertEquals(downloading, fetcher.state.value)

        answer.complete(ReleaseLookup.Found(release(1352)))
        runCurrent()

        assertEquals("the late answer is kept", release(1352), (check.status.value as UpdateStatus.OutOfDate).latest)
        assertEquals("and the download carries on", downloading, fetcher.state.value)
        assertEquals(listOf(url(1324)), fetched)
    }

    @Test
    fun `a failed lookup fetches the one known and says why`() = runTest {
        val fetcher = fetcherKnowing(1324)
        github = { ReleaseLookup.Unavailable("HTTP 403") }
        val transfer = CompletableDeferred<Unit>()
        server = { transfer.await() }

        fetcher.start()
        runCurrent()

        assertEquals(
            UpdateInstall.Downloading(release(1324), null, FetchReason.NEWEST_KNOWN),
            fetcher.state.value,
        )
        assertTrue("HTTP 403" in fetcher.diagnostics().getValue("update.lastTap"))
        val shown = operations.running.value.single()
        assertEquals(OperationKind.UPDATE, shown.kind)
        assertEquals("the strip gives the reason the banner gave", "NEWEST_KNOWN", shown.detail)
    }

    @Test
    fun `without room for it nothing is fetched, and the reason says how much is missing`() = runTest {
        val far = release(1324).let { it.copy(apk = it.apk!!.copy(sizeBytes = Long.MAX_VALUE / 2)) }
        github = { ReleaseLookup.Found(far) }
        check.checkNow("at launch")
        val fetcher = fetcher().also { runCurrent() }

        fetcher.start()
        runCurrent()

        val failed = fetcher.state.value as UpdateInstall.Failed
        assertTrue(failed.why, "not enough space" in failed.why && "MB more" in failed.why)
        assertEquals(emptyList<String>(), fetched)
    }

    @Test
    fun `a lookup that throws is a lookup that failed`() = runTest {
        val fetcher = fetcherKnowing(1324)
        github = { error("odd") }

        fetcher.start()
        runCurrent()

        assertEquals(listOf(url(1324)), fetched)
    }

    @Test
    fun `an answer that the app is up to date fetches nothing and clears the banner`() = runTest {
        val fetcher = fetcherKnowing(1324)
        newestIs(1300)

        fetcher.start()
        runCurrent()

        assertTrue(check.status.value is UpdateStatus.UpToDate)
        assertEquals(UpdateInstall.Idle, fetcher.state.value)
        assertEquals(emptyList<String>(), fetched)
    }

    @Test
    fun `a newer release while one is ready leaves it ready, and a tap keeps it until the newer one is whole`() =
        runTest {
            val fetcher = fetcherWithInHand(1324)
            newestIs(1352)
            check.checkNow("every 30m")
            runCurrent()
            assertEquals(UpdateInstall.Ready(release(1324)), fetcher.state.value)
            val transfer = CompletableDeferred<Unit>()
            server = { target ->
                transfer.await()
                target.writeText("whole")
            }

            fetcher.start()
            runCurrent()

            assertEquals(
                UpdateInstall.Downloading(release(1352), null, FetchReason.NEWEST, inHand = release(1324)),
                fetcher.state.value,
            )
            assertTrue("the one in hand is kept meanwhile", onDisk(1324))
            transfer.complete(Unit)
            runCurrent()
            assertEquals(UpdateInstall.Ready(release(1352)), fetcher.state.value)
            assertFalse("and goes once the newer one is ready", onDisk(1324))
        }

    @Test
    fun `when the newer one fails the one in hand can still be installed`() = runTest {
        val fetcher = fetcherWithInHand(1324)
        newestIs(1352)
        server = { emit(DownloadState.Failed("network error")) }

        fetcher.start()
        runCurrent()

        assertEquals(UpdateInstall.Failed(release(1352), "network error", release(1324)), fetcher.state.value)
        assertEquals(release(1324), fetcher.releaseToInstall())
        assertTrue(onDisk(1324))
    }

    @Test
    fun `cancelling goes back to the one in hand, or to nothing`() = runTest {
        val fetcher = fetcherWithInHand(1324)
        newestIs(1352)
        server = { delay(60_000) }
        fetcher.start()
        runCurrent()
        assertNull("nothing to install while another is fetched", fetcher.releaseToInstall())

        fetcher.cancel()
        runCurrent()

        assertEquals(UpdateInstall.Ready(release(1324)), fetcher.state.value)
        assertTrue(onDisk(1324))
    }

    @Test
    fun `cancelling while GitHub is asked fetches nothing`() = runTest {
        val fetcher = fetcherKnowing(1324)
        github = {
            delay(60_000)
            ReleaseLookup.Found(release(1352))
        }
        fetcher.start()
        runCurrent()

        fetcher.cancel()
        advanceTimeBy(9_000)
        runCurrent()

        assertEquals(UpdateInstall.Idle, fetcher.state.value)
        assertEquals(emptyList<String>(), fetched)
    }

    @Test
    fun `a newer release during a download lets it finish, and a second tap does not restart it`() = runTest {
        val fetcher = fetcherKnowing(1324)
        val transfer = CompletableDeferred<Unit>()
        server = { target ->
            emit(DownloadState.Downloading(80, SIZE))
            transfer.await()
            target.writeText("whole")
        }
        fetcher.start()
        runCurrent()
        newestIs(1352)
        check.checkNow("every 30m")
        fetcher.start()
        runCurrent()

        assertEquals(UpdateInstall.Downloading(release(1324), 80), fetcher.state.value)
        assertEquals(listOf(url(1324)), fetched)

        transfer.complete(Unit)
        runCurrent()
        assertEquals(UpdateInstall.Ready(release(1324)), fetcher.state.value)
    }

    @Test
    fun `an older download at least half here is finished first, then the next tap fetches the newest`() = runTest {
        part(1324, bytes = 50)
        val fetcher = fetcherKnowing(1324)
        newestIs(1352)

        fetcher.start()
        runCurrent()

        assertEquals(listOf(url(1324)), fetched)
        assertEquals(UpdateInstall.Ready(release(1324)), fetcher.state.value)

        fetcher.start()
        runCurrent()
        assertEquals(listOf(url(1324), url(1352)), fetched)
        assertEquals(UpdateInstall.Ready(release(1352)), fetcher.state.value)
    }

    @Test
    fun `an older download less than half here is dropped for the newest`() = runTest {
        part(1324, bytes = 49)
        val fetcher = fetcherKnowing(1324)
        newestIs(1352)

        fetcher.start()
        runCurrent()

        assertEquals(listOf(url(1352)), fetched)
        assertFalse(File(temp.root, "totum-0.1.1324.apk.part").exists())
    }

    @Test
    fun `an older download that breaks off again stays to be finished`() = runTest {
        part(1324, bytes = 80)
        val fetcher = fetcherKnowing(1352)
        server = { emit(DownloadState.Failed("network error")) }

        fetcher.start()
        runCurrent()

        assertEquals(UpdateInstall.Failed(release(1324), "network error"), fetcher.state.value)
        assertTrue(File(temp.root, "totum-0.1.1324.apk.part").exists())
    }

    @Test
    fun `an older download the server no longer has makes way for the newest in the same tap`() = runTest {
        part(1324, bytes = 80)
        val fetcher = fetcherKnowing(1352)
        server = { target ->
            if ("1324" in target.name) emit(DownloadState.Failed("HTTP 404")) else target.writeText("whole")
        }

        fetcher.start()
        runCurrent()

        assertEquals(listOf(url(1324), url(1352)), fetched)
        assertEquals(UpdateInstall.Ready(release(1352)), fetcher.state.value)
    }

    @Test
    fun `an update downloaded before the app was closed is offered again without fetching it`() = runTest {
        files.remember(release(1324))
        files.apkOf(release(1324)).writeText("whole")

        val fetcher = fetcherKnowing(1352)

        assertEquals(UpdateInstall.Ready(release(1324)), fetcher.state.value)
        assertEquals(emptyList<String>(), fetched)
        assertEquals("no notice for what is not news", emptyList<String>(), news.said)
    }

    @Test
    fun `an update downloaded before that does not check out is never offered and never finished`() = runTest {
        files.remember(release(1324))
        files.apkOf(release(1324)).writeText(BAD)
        val fetcher = fetcherKnowing(1352)
        assertEquals(UpdateInstall.Idle, fetcher.state.value)

        fetcher.start()
        runCurrent()

        assertEquals(listOf(url(1352)), fetched)
        assertEquals(UpdateInstall.Ready(release(1352)), fetcher.state.value)
    }

    @Test
    fun `a downloaded file that does not check out is refused, deleted and never ready`() = runTest {
        val fetcher = fetcherKnowing(1324)
        server = { it.writeText(BAD) }

        fetcher.start()
        runCurrent()

        assertEquals(UpdateInstall.Refused(release(1324), "it is bad"), fetcher.state.value)
        assertNull(fetcher.releaseToInstall())
        assertFalse(onDisk(1324))
        assertEquals(listOf("refused v0.1.1324"), news.said)
    }

    private fun TestScope.nothingToInstall(
        fetcher: UpdateFetcher,
        named: Release,
        answers: suspend FlowCollector<DownloadState>.(File) -> Unit,
    ) {
        github = { ReleaseLookup.Found(named) }
        server = answers
        fetcher.start()
        runCurrent()

        val now = fetcher.state.value
        assertTrue("$now", now is UpdateInstall.Failed && now.isBeingReplaced && "few minutes" in now.why)
        assertNull(fetcher.releaseToInstall())
        assertFalse(files.apkOf(named).exists())
    }

    @Test
    fun `while a browser is being put up nothing can be installed, and a later tap gets it`() = runTest {
        val works = server
        val fetcher = fetcher()
        nothingToInstall(fetcher, browser(1324)) { it.writeText(NEWER) }
        nothingToInstall(fetcher, browser(1324)) { emit(DownloadState.Failed("HTTP 404")) }
        nothingToInstall(fetcher, browser(1324).copy(apk = null)) { error("there is nothing to ask for") }

        github = { ReleaseLookup.Found(browser(1325)) }
        server = works
        fetcher.start()
        runCurrent()

        assertEquals(UpdateInstall.Ready(browser(1325)), fetcher.state.value)
    }

    @Test
    fun `once the app is up to date the old files go`() = runTest {
        part(1299, bytes = 80)
        fetcherKnowing(1300)

        assertEquals(emptyList<String>(), temp.root.list().orEmpty().toList())
    }

    private companion object {
        const val SIZE = 100L
        const val BAD = "bad"
        const val NEWER = "newer than its name"
    }
}
