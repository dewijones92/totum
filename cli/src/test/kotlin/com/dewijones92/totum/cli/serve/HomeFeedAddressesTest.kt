package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobRequest
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.polite.Politeness
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** What a feed's own address may reach from the Pi (ADR 110). 127.0.0.1 stands for outside, 127.0.0.2 for the home. */
class HomeFeedAddressesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = OwnedScope()
    private val outside = MockWebServer().apply { start(InetAddress.getByName("127.0.0.1"), 0) }
    private val inside = MockWebServer().apply { start(InetAddress.getByName("127.0.0.2"), 0) }

    @After
    fun stop() {
        scope.shutDown()
        outside.close()
        inside.close()
    }

    private fun home(rewrites: String? = null) = HomeDownloads(
        dataDir = tmp.newFolder("data"),
        downloadDir = tmp.newFolder("downloads"),
        scope = scope,
        rewrites = rewritesFrom(rewrites),
        freeFloorBytes = 0,
        polite = Politeness(),
        mayReach = { it.hostAddress == "127.0.0.1" },
    )

    private fun episode(url: String, id: String = "episode-1") = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("feed"),
            "An episode",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of(url),
        ),
        PlayHandle.Podcast(),
    )

    private fun sound() = MockResponse.Builder().code(200).setHeader("Content-Type", "audio/mpeg").body("sound").build()

    private fun movedTo(url: String) = MockResponse.Builder().code(302).setHeader("Location", url).build()

    private val insideUrl = "http://127.0.0.2:${inside.port}/ep.mp3"
    private val outsideUrl = "http://127.0.0.1:${outside.port}/ep.mp3"

    private fun HomeDownloads.fetched(url: String): HomeJob = runBlocking {
        start(HomeJobRequest(episode(url).toBackup(), audioOnly = true))
        val limit = System.currentTimeMillis() + WAIT_MS
        while (System.currentTimeMillis() < limit) {
            val settled = jobs().jobs.firstOrNull { it.state == HomeJobState.DONE || it.error != null }
            if (settled != null) return@runBlocking settled
            Thread.sleep(POLL_MS)
        }
        throw AssertionError("the download did not settle")
    }

    @Test
    fun `an episode outside is fetched, through a redirect that stays outside`() {
        outside.enqueue(movedTo("/moved.mp3"))
        outside.enqueue(sound())

        assertEquals(HomeJobState.DONE, home().fetched(outsideUrl).state)
    }

    @Test
    fun `an episode whose address is at home is not asked for, and is not tried again`() {
        val job = home().fetched(insideUrl)

        assertEquals(HomeJobState.FAILED, job.state)
        assertTrue(job.error, job.error.orEmpty().contains("is on the home network"))
        assertNull("nothing is planned", job.retry)
        assertEquals(0, inside.requestCount)
    }

    @Test
    fun `an episode that redirects into the home is not followed there`() {
        outside.enqueue(movedTo(insideUrl))

        val job = home().fetched(outsideUrl)

        assertEquals(HomeJobState.FAILED, job.state)
        assertNull("nothing is planned", job.retry)
        assertEquals(1, outside.requestCount)
        assertEquals(0, inside.requestCount)
    }

    @Test
    fun `an address the owner named is fetched at home, rewritten or as it stands`() {
        inside.enqueue(sound())
        assertEquals(HomeJobState.DONE, home("https://feeds.home/=$insideUrl?").fetched("https://feeds.home/1").state)
    }

    @Test
    fun `an address the owner named to stay as it is is fetched at home`() {
        inside.enqueue(sound())
        val own = "http://127.0.0.2:${inside.port}/"

        assertEquals(HomeJobState.DONE, home("$own=$own").fetched(insideUrl).state)
    }

    @Test
    fun `a player is handed an address outside or one that is silent, but none that leads home`() = runBlocking {
        val home = home()
        outside.enqueue(sound())
        assertEquals(outsideUrl, home.soundOf(episode(outsideUrl)))

        outside.enqueue(movedTo(insideUrl))
        assertNull(home.soundOf(episode(outsideUrl)))
        assertNull(home.soundOf(episode(insideUrl)))
        assertEquals(0, inside.requestCount)

        outside.close()
        val silent = outsideUrl
        assertEquals(silent, home.soundOf(episode(silent)))
    }

    private fun noSecureConnectionAt(host: String) = ServerSocket(0, BACKLOG, InetAddress.getByName(host)).also {
        thread(isDaemon = true) {
            runCatching {
                while (true) it.accept().use { caller -> caller.getOutputStream().write("not TLS\n".toByteArray()) }
            }
        }
    }

    @Test
    fun `an address at home is not handed over when no secure connection to it can be made`() = runBlocking {
        val home = home()
        noSecureConnectionAt("127.0.0.2").use { device ->
            val address = "https://127.0.0.2:${device.localPort}/ep.mp3"
            assertNull(home.soundOf(episode(address)))

            outside.enqueue(movedTo(address))
            assertNull("nor when an address outside leads there", home.soundOf(episode(outsideUrl)))
        }
        noSecureConnectionAt("127.0.0.1").use { server ->
            val address = "https://127.0.0.1:${server.localPort}/ep.mp3"
            assertEquals("outside, that is the player's to report", address, home.soundOf(episode(address)))
        }
    }

    @Test
    fun `an address at home where nothing answers is not handed over`() = runBlocking {
        val silent = insideUrl
        inside.close()

        assertNull(home().soundOf(episode(silent)))
    }

    @Test
    fun `an item at the home server's own address plays from the copy here, and its job is accepted`() = runBlocking {
        val server = "http://127.0.0.1:${outside.port}"
        val home = home("$server/ts/=http://127.0.0.2:${inside.port}/")
        outside.enqueue(sound())
        home.fetched(outsideUrl)
        val own = episode("$server/fetch/files?id=episode-1")

        assertEquals(home.fileOf("episode-1")?.path ?: "no copy", home.soundOf(own))
        assertTrue(home.start(HomeJobRequest(own.toBackup(), audioOnly = true)) is Started.Accepted)
        assertEquals(HomeJobState.DONE, home.jobs().jobs.single().state)
        assertEquals("the server was asked for its own copy", 1, outside.requestCount)
    }

    @Test
    fun `the home server's own address is handed over as it stands when the copy is not here`() = runBlocking {
        val own = "http://127.0.0.1:${outside.port}/fetch/files?id=episode-2"
        outside.enqueue(MockResponse.Builder().code(401).build())

        assertEquals(own, home().soundOf(episode(own, id = "episode-2")))
    }

    @Test
    fun `a file a phone shares is handed over at its address on the home network`() = runBlocking {
        val shared = "http://127.0.0.2:${inside.port}/p/0123456789abcdef/media.mp4"
        val phoneFile = PhoneMediaIds.id(PhoneMediaKind.VIDEO, PhoneMediaIds.keyOf("7", "/storage/a.mp4")).value
        val home = home()

        assertEquals(shared, home.soundOf(episode(shared, id = phoneFile)))
        assertNull("an episode has no such address", home.soundOf(episode(shared)))
        assertNull("nor a phone another one", home.soundOf(episode(insideUrl, id = phoneFile)))
        assertEquals(0, inside.requestCount)
    }

    @Test
    fun `only the public internet is outside`() {
        listOf("1.1.1.1", "100.63.255.255", "100.128.0.1", "172.15.0.1", "172.32.0.1", "2606:4700::1111").forEach {
            assertTrue(it, isOutside(InetAddress.getByName(it)))
        }
        listOf(
            "127.0.0.1", "127.8.8.8", "0.0.0.0", "10.13.13.2", "172.18.0.2", "192.168.0.5", "169.254.1.1", "100.64.0.1",
            "224.0.0.251", "255.255.255.255", "::", "::1", "::ffff:192.168.0.5", "fd00::5", "fe80::1", "ff02::fb",
            "64:ff9b::c0a8:5",
        ).forEach { assertFalse(it, isOutside(InetAddress.getByName(it))) }
    }

    private companion object {
        const val WAIT_MS = 20_000L
        const val POLL_MS = 50L
        const val BACKLOG = 5
    }
}
