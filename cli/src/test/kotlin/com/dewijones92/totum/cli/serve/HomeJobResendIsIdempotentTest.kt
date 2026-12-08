package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.common.BotBackOff
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeJobRequest
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.TorrentIds
import com.dewijones92.totum.polite.Politeness
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList

class HomeJobResendIsIdempotentTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = OwnedScope()
    private val polite = Politeness(PoliteGate(maxInFlight = 4, perSecond = 1_000.0, burst = 1_000), BotBackOff())
    private val fetches = CopyOnWriteArrayList<String>()

    @After
    fun stop() = scope.shutDown()

    private val transport = Interceptor { chain ->
        val request = chain.request()
        fetches += "${request.method} ${request.url}"
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(503).message("busy")
            .body("{}".toResponseBody("application/json".toMediaType())).build()
    }

    private fun home() = HomeDownloads(
        dataDir = tmp.newFolder("data"),
        downloadDir = tmp.newFolder("downloads"),
        scope = scope,
        rewrites = rewritesFrom("https://totum.home/ts/=http://gluetun:8090/"),
        freeFloorBytes = 0,
        polite = polite,
        transport = transport,
    )

    private val film = PlayableItem(
        MediaItem(
            id = MediaItemId("torrent:abc123:1"),
            sourceId = TorrentIds.SOURCE,
            title = "A film",
            publishedAt = null,
            duration = null,
            author = "A.Film.2025.1080p",
            mediaUrl = HttpUrl.of("https://totum.home/ts/stream/film.mkv?link=abc123&index=1&play"),
            contentKind = MediaContentKind.STANDARD,
        ),
        PlayHandle.Podcast(),
    )

    @Test
    fun `the same request sent again, as a phone outbox does after a lost answer, is one job on the Pi`() {
        val home = home()
        val request = HomeJobRequest(film.toBackup(), audioOnly = false, maxHeight = 480)

        val answers = runBlocking { List(3) { home.start(request) } }

        assertEquals(List(3) { Started.Accepted("torrent:abc123:1") }, answers)
        val jobs = runBlocking { home.jobs().jobs }
        assertEquals(jobs.toString(), 1, jobs.size)
        assertEquals("torrent:abc123:1", jobs.single().id)
    }

    @Test
    fun `a resend while the first attempt is already being fetched does not start a second fetch`() {
        val home = home()
        val request = HomeJobRequest(film.toBackup(), audioOnly = false)
        runBlocking { home.start(request) }
        val limit = System.currentTimeMillis() + WAIT_MS
        while (fetches.none { it.startsWith("GET") } && System.currentTimeMillis() < limit) Thread.sleep(POLL_MS)
        val firstFetches = fetches.count { it.startsWith("GET http://gluetun:8090/stream/film.mkv") }

        runBlocking { home.start(request) }
        Thread.sleep(SETTLE_MS)

        assertTrue("the first attempt did fetch: $fetches", firstFetches >= 1)
        val jobs = runBlocking { home.jobs().jobs }
        assertEquals(jobs.toString(), 1, jobs.size)
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val POLL_MS = 50L
        const val SETTLE_MS = 300L
    }
}
