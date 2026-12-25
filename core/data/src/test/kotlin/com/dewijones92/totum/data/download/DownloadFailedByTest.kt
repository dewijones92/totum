package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.domain.cause
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.ConnectException
import java.net.ProtocolException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

class DownloadFailedByTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val episode = MediaItem(
        id = MediaItemId("ep-1"),
        sourceId = SourceId("feed-1"),
        title = "An episode",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example/ep-1.mp3"),
    ).asPlayable()

    @Test
    fun `a broken connection is network trouble by its type, whatever it says`() {
        listOf(
            ConnectException("Failed to connect to feeds.example/192.0.2.10:4103"),
            SocketTimeoutException("words nobody has seen"),
            SocketException("Software caused something new"),
            UnknownHostException("cdn410.example"),
            SSLException("closed by peer"),
            SSLHandshakeException("connection closed"),
            ProtocolException("unexpected end of something"),
            IOException("stream was reset: 403"),
            IOException(),
        ).forEach { assertEquals("$it", DownloadFailureCause.NETWORK, downloadFailedBy(it).cause) }
    }

    @Test
    fun `a full disk is a full disk, also when it is only named as what lay under the error`() {
        listOf(
            IOException("write failed: ENOSPC (No space left on device)"),
            FileNotFoundException("/data/ep-1.part: open failed: ENOSPC (No space left on device)"),
            IOException("could not write", IOException("No space left on device")),
        ).forEach { assertEquals("$it", DownloadFailureCause.OUT_OF_SPACE, downloadFailedBy(it).cause) }
    }

    @Test
    fun `what no waiting for the network can mend is not called the network`() {
        listOf(
            FileNotFoundException("/data/ep-1.part: open failed: EACCES (Permission denied)"),
            FileAlreadyExistsException(File("/data/ep-1.media")),
            UnknownServiceException("CLEARTEXT communication to feeds.example not permitted"),
            SSLPeerUnverifiedException("Hostname feeds.example not verified"),
            SSLHandshakeException("Trust anchor not found").apply { initCause(CertificateException("no trust")) },
            ProtocolException("Too many follow-up requests: 21"),
        ).forEach { assertEquals("$it", DownloadFailureCause.OTHER, downloadFailedBy(it).cause) }
    }

    @Test
    fun `an episode whose connection breaks without a word waits for the network`() = runTest {
        val client = OkHttpClient.Builder().addInterceptor { throw IOException() }.build()

        val failed = HttpDownloadStrategy(client).download(episode, File(temp.root, "ep-1.media"), true).last()

        assertEquals(DownloadFailureCause.NETWORK, (failed as DownloadState.Failed).cause)
        assertEquals("network error", failed.reason)
    }
}
