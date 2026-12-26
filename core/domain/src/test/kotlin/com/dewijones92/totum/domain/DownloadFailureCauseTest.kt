package com.dewijones92.totum.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadFailureCauseTest {

    private fun causeOf(reason: String) = DownloadState.Failed(reason).cause

    @Test
    fun `the read timeout that ended Dewi's downloads on the train is a network trouble`() {
        assertEquals(
            DownloadFailureCause.NETWORK,
            causeOf(
                "Extractor(detail=ERROR: [download] Got error: " +
                    "HTTPSConnectionPool(host='rr1---sn-8vq54vox03-cgne.googlevideo.com', port=443): Read timed out.)",
            ),
        )
    }

    @Test
    fun `a broken pipe is a network trouble`() {
        assertEquals(
            DownloadFailureCause.NETWORK,
            causeOf(
                "Extractor(detail=ERROR: [download] Got error: " +
                    "(\"Connection broken: BrokenPipeError(32, 'Broken pipe')\", BrokenPipeError(32, 'Broken pipe')))",
            ),
        )
    }

    @Test
    fun `a bare timeout from the HTTP client is a network trouble`() {
        assertEquals(DownloadFailureCause.NETWORK, causeOf("timeout"))
    }

    @Test
    fun `no route, no DNS and a dropped connection are network trouble`() {
        listOf(
            "Failed to establish a new connection: [Errno 113] No route to host",
            "Unable to resolve host \"example.test\": No address associated with hostname",
            "Software caused connection abort",
            "Connection reset by peer",
            "unexpected end of stream",
            "Network is unreachable",
        ).forEach { assertEquals(it, DownloadFailureCause.NETWORK, causeOf(it)) }
    }

    @Test
    fun `a server error or a rate limit is network trouble because waiting fixes it`() {
        assertEquals(DownloadFailureCause.NETWORK, causeOf("HTTP 503"))
        assertEquals(
            DownloadFailureCause.NETWORK,
            causeOf("ERROR: unable to download video data: HTTP Error 502: Bad Gateway"),
        )
        assertEquals(DownloadFailureCause.NETWORK, causeOf("HTTP Error 429: Too Many Requests"))
    }

    @Test
    fun `a 403 is a refusal, not network trouble, even when the extractor wraps it as a network error`() {
        assertEquals(
            DownloadFailureCause.REFUSED,
            causeOf("Network(detail=ERROR: unable to download video data: HTTP Error 403: Forbidden)"),
        )
    }

    @Test
    fun `a connection cut in the middle is network trouble in every wording, whatever digits it counts`() {
        listOf(
            "ERROR: [download] Got error: 4103 bytes read, 14030 more expected. Giving up after 3 retries",
            "ERROR: [download] Got error: Downloaded 4100 bytes, expected 40300 bytes. Giving up after 3 retries",
            "Extractor(detail=ERROR: content too short (expected 40300 bytes and served 4100))",
            "Network(detail=connection broken: 4 tries in a row brought no new byte (last: 4103 bytes read))",
        ).forEach {
            assertEquals(it, DownloadFailureCause.NETWORK, causeOf(it))
            assertFalse(it, DownloadState.Failed(it).deservesAnotherRoute)
        }
    }

    @Test
    fun `a fragment the server does not have is tried a few times and then left for Retry`() {
        assertEquals(
            DownloadFailureCause.OTHER,
            causeOf("ERROR: [download] Got error: HTTP Error 404: Not Found. Giving up after 3 retries"),
        )
        assertEquals(
            DownloadFailureCause.REFUSED,
            causeOf("ERROR: [download] Got error: HTTP Error 410: Gone. Giving up after 3 retries"),
        )
    }

    @Test
    fun `a 403 or a 410 is a refusal in each wording a route gives it`() {
        listOf(
            "HTTP 403",
            "HTTP 410",
            "HTTP 403 at byte 1048576 of 27000000",
            "HTTP/1.1 403",
            "ERROR: unable to download video data: HTTP Error 403: Forbidden",
            "ERROR: [download] Got error: HTTP Error 410: Gone. Giving up after 3 retries",
            "InvalidResponseCodeException: Response code: 403",
            "403 forbidden",
        ).forEach { assertEquals(it, DownloadFailureCause.REFUSED, causeOf(it)) }
    }

    @Test
    fun `a 403 or a 410 in an address, a port, a length or an id is not a refusal`() {
        listOf(
            "Failed to connect to feeds.example/192.0.2.10:4103" to DownloadFailureCause.NETWORK,
            "Failed to connect to 192.0.2.1/192.0.2.1:403" to DownloadFailureCause.NETWORK,
            "Unable to resolve host \"cdn410.example\": No address associated with hostname" to
                DownloadFailureCause.NETWORK,
            "stopped at byte 410 of 40300: java.net.SocketException: Connection reset" to DownloadFailureCause.NETWORK,
            "HTTP 503 at byte 403 of 410" to DownloadFailureCause.NETWORK,
            "HTTP 404 at byte 0 of 4030" to DownloadFailureCause.OTHER,
            "ERROR: [youtube] a410b403xyz: something nobody has seen" to DownloadFailureCause.OTHER,
        ).forEach { (said, cause) ->
            assertEquals(said, cause, causeOf(said))
            assertFalse(said, DownloadState.Failed(said).deservesAnotherRoute)
        }
    }

    @Test
    fun `the words a dropped link leaves behind are network trouble`() {
        listOf(
            "Failed to connect to feeds.example/192.0.2.10:443",
            "stream was reset: CANCEL",
            "closed by peer",
            "Socket closed",
            "network error",
        ).forEach { assertEquals(it, DownloadFailureCause.NETWORK, causeOf(it)) }
    }

    @Test
    fun `being told to wait is its own cause, also when YouTube words it as a video that is unavailable`() {
        listOf(
            "ERROR: [youtube] C6pdB9oikdo: Video unavailable. This content isn't available, try again later. " +
                "The current session has been rate-limited by YouTube for up to an hour.",
            "ERROR: [youtube] C6pdB9oikdo: Sign in to confirm you’re not a bot",
            "Extractor(detail=anonymous YouTube is backing off after a bot check)",
        ).forEach {
            assertEquals(it, DownloadFailureCause.TOLD_TO_WAIT, causeOf(it))
            assertTrue(it, DownloadState.Failed(it).deservesAnotherRoute)
            assertFalse(it, DownloadState.Failed(it).isPermanent)
        }
        assertEquals(DownloadFailureCause.PERMANENT, causeOf("ERROR: [youtube] C6pdB9oikdo: Video unavailable"))
    }

    @Test
    fun `a cause that came with the failure is not read again from its words`() {
        val failed = DownloadState.Failed("members-only, and HTTP 403", DownloadFailureCause.NETWORK)

        assertEquals(DownloadFailureCause.NETWORK, failed.cause)
        assertFalse(failed.isPermanent)
        assertFalse(failed.isRefusal)
    }

    @Test
    fun `a 404 is not waited out for ever`() {
        assertEquals(
            DownloadFailureCause.OTHER,
            causeOf("Network(detail=ERROR: unable to download video data: HTTP Error 404: Not Found)"),
        )
    }

    @Test
    fun `members-only is permanent whatever else the text says`() {
        assertEquals(
            DownloadFailureCause.PERMANENT,
            causeOf("ERROR: [youtube] x: Join this channel to get access to members-only content (timed out)"),
        )
    }

    @Test
    fun `a full disk is its own cause and is never waited out`() {
        assertEquals(DownloadFailureCause.OUT_OF_SPACE, causeOf("[Errno 28] No space left on device"))
        assertEquals(DownloadFailureCause.OUT_OF_SPACE, causeOf("write failed: ENOSPC (No space left on device)"))
    }

    @Test
    fun `anything unrecognised is OTHER, so it is retried a few times and then left for Retry`() {
        assertEquals(DownloadFailureCause.OTHER, causeOf("something nobody has seen before"))
        assertEquals(DownloadFailureCause.OTHER, causeOf(""))
    }

    @Test
    fun `a picture that stopped says how far it got, and is not tried again by itself`() {
        for (at in listOf(StoppedAt(40), StoppedAt(40, refused = true))) {
            val stopped = pictureStopped(at)

            assertEquals(at, stopped.pictureStoppedAt)
            assertEquals(DownloadFailureCause.PERMANENT, stopped.cause)
        }
        assertEquals(null, DownloadState.Failed(ONLY_ITS_SOUND).pictureStoppedAt)
    }
}
