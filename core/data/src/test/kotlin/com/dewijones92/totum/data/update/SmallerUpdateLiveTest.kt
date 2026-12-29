package com.dewijones92.totum.data.update

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.net.OkHttpTextFetcher
import com.dewijones92.totum.domain.DownloadState
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Two real releases, from GitHub itself. The file has to have the SHA-256 that GitHub gives, or the test fails. */
class SmallerUpdateLiveTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `an older release helps to make the newest one`() = runBlocking {
        val older = System.getenv("RUN_LIVE_UPDATE").orEmpty()
        assumeTrue("set RUN_LIVE_UPDATE to an older tag, such as v0.1.1967, to run this", older.isNotEmpty())
        val client = OkHttpClient()
        val source = GitHubLatestRelease(OkHttpTextFetcher(client), leadsTo = leadsTo(client))
        val newest = (source.latest() as ReleaseLookup.Found).release
        val installed = temp.newFile("installed.apk")
        val address = HttpUrl.of("https://github.com/dewijones92/totum/releases/download/$older/totum.apk")
        client.newCall(Request.Builder().url(address.value).build()).execute().use { answer ->
            installed.outputStream().use { answer.body.byteStream().copyTo(it) }
        }
        val target = File(temp.root, "made.apk")
        val whole = DownloadStrategy { _, _, _ -> flow { emit(DownloadState.Failed("the whole file was asked for")) } }
        val smaller = SmallerUpdate(client, { installed }, whole)

        val size = smaller.sizeOf(newest)!!
        val end = smaller.download(newest, newest.apkDownload()!!, target).last()

        println("live update $older -> ${newest.tag}: ${size.toFetch} of ${size.whole} bytes were fetched")
        assertEquals(newest.tag, source.newestTag())
        assertEquals(DownloadState.Downloaded(target.absolutePath), end)
        assertTrue("$size", size.toFetch < size.whole / 2)
    }
}
