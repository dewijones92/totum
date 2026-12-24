package com.dewijones92.totum.data.update

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.HttpDownloadStrategy
import com.dewijones92.totum.domain.DownloadState
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateChoiceTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun version(build: Int) = AppVersion.parse("0.1.$build")!!

    private fun release(build: Int, size: Long? = 100) = Release(
        version(build),
        "v0.1.$build",
        HttpUrl.of("https://example.org/v0.1.$build"),
        null,
        ReleaseApk(HttpUrl.of("https://example.org/v0.1.$build/totum.apk"), size),
    )

    private fun choose(
        vararg held: HeldUpdate,
        answered: Boolean = true,
        inHand: Int? = null,
    ) = chooseUpdate(version(1300), release(1352), answered, held.toList(), inHand?.let(::version))

    private fun part(build: Int, bytes: Long, size: Long? = 100) =
        HeldUpdate(release(build, size), bytes, whole = false)

    @Test
    fun `with nothing here the newest is fetched, and the reason says whether GitHub answered`() {
        assertEquals(UpdateChoice(release(1352), FetchReason.NEWEST), choose())
        assertEquals(UpdateChoice(release(1352), FetchReason.NEWEST_KNOWN), choose(answered = false))
    }

    @Test
    fun `an older part is finished first from exactly half`() {
        assertEquals(UpdateChoice(release(1324), FetchReason.FINISHING), choose(part(1324, 50)))
        assertEquals(UpdateChoice(release(1352), FetchReason.NEWEST), choose(part(1324, 49)))
    }

    @Test
    fun `an older part is finished first when GitHub did not answer too`() {
        assertEquals(FetchReason.FINISHING, choose(part(1324, 80), answered = false).reason)
    }

    @Test
    fun `a part whose whole size is unknown is not called half there`() {
        assertEquals(release(1352), choose(part(1324, 80, size = null)).release)
    }

    @Test
    fun `a part no newer than the installed app or the one in hand is never finished`() {
        assertEquals(release(1352), choose(part(1300, 90)).release)
        assertEquals(release(1352), choose(part(1299, 90)).release)
        assertEquals(release(1352), choose(part(1324, 90), inHand = 1324).release)
        assertEquals(release(1330), choose(part(1330, 90), inHand = 1324).release)
    }

    @Test
    fun `a part of the newest release itself is simply the newest`() {
        assertEquals(UpdateChoice(release(1352), FetchReason.NEWEST), choose(part(1352, 90)))
    }

    @Test
    fun `of two parts over half the newer is finished`() {
        assertEquals(release(1330), choose(part(1324, 90), part(1330, 60)).release)
    }

    @Test
    fun `a whole older file counts as half there`() {
        val whole = HeldUpdate(release(1324, size = null), 100, whole = true)

        assertEquals(UpdateChoice(release(1324, size = null), FetchReason.FINISHING), choose(whole))
    }

    @Test
    fun `a file the server no longer has is told from any other failure, in the words the download uses`() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            suspend fun failureOf(code: Int): String {
                server.enqueue(MockResponse.Builder().code(code).build())
                val asked = release(1324).copy(apk = ReleaseApk(HttpUrl.of(server.url("/totum.apk").toString()), 100))
                val steps = HttpDownloadStrategy(OkHttpClient())
                    .download(asked.apkDownload()!!, temp.newFile("$code.apk"), audioOnly = false).toList()
                return (steps.last() as DownloadState.Failed).reason
            }

            assertTrue(saysTheFileIsGone(failureOf(404)))
            assertTrue(saysTheFileIsGone(failureOf(410)))
            assertFalse(saysTheFileIsGone(failureOf(403)))
            assertFalse(saysTheFileIsGone("network error"))
        } finally {
            server.close()
        }
    }
}
