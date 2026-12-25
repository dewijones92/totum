package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.InMemoryOutbox
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.data.home.QueuedJob
import com.dewijones92.totum.data.torrent.fake.FakeHomeTorrentServer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.DownloadChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SendHomeOutboxTest {

    private val api = FakeHomeApi()
    private val torrents = FakeHomeTorrentServer()
    private val store = InMemoryOutbox()
    private val operations = Operations()
    private var online = true
    private var now = 5_000L
    private val said = mutableListOf<String>()
    private val tokens = OAuthTokens(AccessToken("a"), RefreshToken("r"), 9)
    private val video = PlayableItem(
        MediaItem(MediaItemId("abcdefghijk"), SourceId("s"), "A film", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")),
    )

    private val notices = object : HomeNotices {
        override fun started(title: String) { said += "started $title" }
        override fun ready(title: String) { said += "ready $title" }
        override fun refused(title: String, why: String) { said += "refused $title: $why" }
        override fun problem(key: String, text: String) { said += "problem $text" }
        override fun waiting(title: String, online: Boolean) { said += "waiting $title online=$online" }
    }

    private fun home(scope: CoroutineScope, outbox: InMemoryOutbox = store, apiToUse: FakeHomeApi = api) =
        HomeDownloads(
            apiToUse,
            PhoneSide({ tokens }, { listOf(PhoneDecoder("avc", 1080, true)) }, { false }, online = { online }),
            FakeDownloadManager(),
            operations,
            notices,
            scope,
            Pacing(pollMs = 1),
            HomeMemory(clock = { now }, outbox = outbox),
        )

    private fun sender(home: HomeDownloads) = SendHome(
        home,
        { torrents },
        { _ ->
            MediaItem(
                MediaItemId("abcdefghijk"),
                SourceId("yt"),
                "Described title",
                publishedAt = null,
                duration = null
            )
        },
        { DownloadChoice.Video(720) },
    )

    @Test
    fun `a send made while home is away is held and persisted, and nothing reaches the Pi`() = runTest {
        val home = home(backgroundScope)
        api.away = true

        val started = home.startNow(video, DownloadChoice.Video(480))

        assertEquals(Started.Held(becauseOffline = false), started)
        assertEquals(listOf("abcdefghijk"), home.waiting.value.map { it.key })
        assertEquals("what is waiting survives a restart", home.waiting.value, store.load())
        assertTrue(api.piJobs.isEmpty())
        assertEquals(listOf("waiting A film online=true"), said)
    }

    @Test
    fun `a held send goes when home answers again, once, and the entry is gone`() = runTest {
        val home = home(backgroundScope)
        api.away = true
        home.startNow(video, DownloadChoice.Video(480))

        api.away = false
        home.refresh("back")

        assertEquals(listOf("abcdefghijk"), api.piJobs.keys.toList())
        assertEquals(480, api.piJobs.getValue("abcdefghijk").maxHeight)
        assertTrue(home.waiting.value.isEmpty())
        assertTrue(store.load().isEmpty())
        assertEquals(listOf("waiting A film online=true", "started A film"), said)
        home.refresh("again")
        assertEquals("a second refresh sends nothing more", 1, api.started.size)
    }

    @Test
    fun `the Pi hears whether a person asked, also when the ask had to wait`() = runTest {
        val home = home(backgroundScope)

        home.startNow(video, null)
        home.startNow(video, null, automatic = true)
        api.away = true
        home.startNow(video, null)
        api.away = false
        home.refresh("back")

        assertEquals(listOf(true, false, true), api.started.map { it.byHand })
    }

    @Test
    fun `a held ask for a film whose disk is away is answered aloud when it arrives`() = runTest {
        val home = home(backgroundScope)
        api.away = true
        home.startNow(video, null)

        api.away = false
        api.refuse = "💽 The Pi's film disk seems to be away, so nothing was fetched."
        home.refresh("hours later")

        assertTrue(said.toString(), "refused A film: ${api.refuse}" in said)
        assertTrue(home.waiting.value.isEmpty())
    }

    @Test
    fun `an answer lost on the way back and a resend still make one job on the Pi`() = runTest {
        val home = home(backgroundScope)
        api.loseNextAnswer = true

        val first = home.startNow(video, DownloadChoice.Video(480))
        assertEquals("the Pi took it but the phone never heard", Started.Held(becauseOffline = false), first)
        assertEquals(1, api.piJobs.size)

        home.refresh("back")

        assertEquals("the same request arrived twice", 2, api.started.size)
        assertEquals("the Pi still holds one job", 1, api.piJobs.size)
        assertTrue(home.waiting.value.isEmpty())
    }

    @Test
    fun `the same item sent twice while home is away is one waiting entry holding the latest ask`() = runTest {
        val home = home(backgroundScope)
        api.away = true

        home.startNow(video, DownloadChoice.Video(480))
        home.startNow(video, DownloadChoice.Video(1080))

        val waiting = home.waiting.value.single() as QueuedJob
        assertEquals(1080, waiting.request.maxHeight)
    }

    @Test
    fun `waiting sends survive a restart and are sent by the next run`() = runTest {
        api.away = true
        home(backgroundScope).startNow(video, DownloadChoice.Sound)

        api.away = false
        val afterRestart = home(backgroundScope)
        afterRestart.refresh("launch")

        assertTrue(api.piJobs.getValue("abcdefghijk").audioOnly)
        assertTrue(afterRestart.waiting.value.isEmpty())
    }

    @Test
    fun `home refusing a held send removes it and says why, it is not retried for ever`() = runTest {
        val home = home(backgroundScope)
        api.away = true
        home.startNow(video, null)

        api.away = false
        api.refuse = "❌ Not enough space on the Pi (1 GB free)"
        home.refresh("back")

        assertTrue(home.waiting.value.isEmpty())
        assertTrue(said.toString(), "refused A film: ❌ Not enough space on the Pi (1 GB free)" in said)
        assertTrue(api.piJobs.isEmpty())
    }

    @Test
    fun `with the phone offline a held send is not even tried, and goes once it is online`() = runTest {
        val home = home(backgroundScope)
        api.away = true
        online = false
        val started = home.startNow(video, null)
        assertEquals(Started.Held(becauseOffline = true), started)

        api.away = false
        home.refresh("pi back, phone still offline")
        assertEquals("nothing was sent while the phone is offline", 0, api.started.size)
        assertEquals(1, home.waiting.value.size)

        online = true
        home.refresh("phone online")
        assertEquals(1, api.piJobs.size)
        assertTrue(home.waiting.value.isEmpty())
    }

    @Test
    fun `a send withdrawn from the list is never sent`() = runTest {
        val home = home(backgroundScope)
        api.away = true
        home.startNow(video, null)

        home.withdraw("abcdefghijk")
        testScheduler.runCurrent()
        api.away = false
        home.refresh("back")

        assertTrue(api.piJobs.isEmpty())
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun `an automatic send is never held, it keeps its own retry`() = runTest {
        val home = home(backgroundScope)
        api.away = true

        val started = home.startNow(video, null, automatic = true)

        assertTrue(started is Started.Refused)
        assertTrue(home.waiting.value.isEmpty())
    }

    @Test
    fun `the request an outbox sends is the one a direct send would have made`() = runTest {
        val direct = FakeHomeApi()
        home(backgroundScope, InMemoryOutbox(), direct).startNow(video, DownloadChoice.Video(720))
        val home = home(backgroundScope)
        api.away = true
        home.startNow(video, DownloadChoice.Video(720))

        api.away = false
        home.refresh("back")

        assertEquals("an old Pi sees exactly the request it always has", direct.started.single(), api.started.single())
    }

    @Test
    fun `a shared video while home is away says it is waiting, and why`() = runTest {
        val home = home(backgroundScope)
        api.away = true

        assertEquals(
            Sent.Waiting("Described title", becauseOffline = false),
            sender(home).send("https://youtu.be/abcdefghijk"),
        )
        online = false
        assertEquals(
            Sent.Waiting("Described title", becauseOffline = true),
            sender(home).send("https://youtu.be/abcdefghijk"),
        )
        assertEquals(1, home.waiting.value.size)
    }

    @Test
    fun `a shared magnet that cannot be prepared while home is away waits, then is sent through the same path`() =
        runTest {
            val home = home(backgroundScope)
            home.shareSender = { text -> sender(home).send(text) }
            api.away = true
            torrents.failure = "the Pi did not answer"

            val sent = sender(home).send("magnet:?xt=urn:btih:abc123&dn=Some%20Show")

            assertEquals(Sent.Waiting("Some Show", becauseOffline = false), sent)
            assertEquals(1, home.waiting.value.size)

            api.away = false
            torrents.failure = null
            home.refresh("back")
            testScheduler.runCurrent()

            assertTrue("the shared link was sent as a job: ${api.piJobs.keys}", api.piJobs.keys.any { "abc123" in it })
            assertTrue(home.waiting.value.isEmpty())
        }

    @Test
    fun `a magnet refused while home is reachable is refused, not held`() = runTest {
        val home = home(backgroundScope)
        torrents.failure = "no such torrent"

        val sent = sender(home).send("magnet:?xt=urn:btih:abc123")

        assertEquals(Sent.Refused(NotSent.NOT_PREPARED), sent)
        assertTrue(home.waiting.value.isEmpty())
    }
}
