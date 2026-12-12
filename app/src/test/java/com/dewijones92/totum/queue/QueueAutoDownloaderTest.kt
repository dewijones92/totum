package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueueAutoDownloaderTest {

    private val dispatcher = StandardTestDispatcher()
    private val downloads = FakeDownloadManager()
    private val queue = MutableStateFlow(QueueSnapshot())

    private fun item(id: String, url: String? = "https://example.com/$id.mp3") = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("feed"),
        title = id,
        publishedAt = null,
        duration = null,
        mediaUrl = url?.let(HttpUrl::of),
    )

    private fun entry(id: String, url: String? = "https://example.com/$id.mp3") =
        QueueEntry(PlayableItem(item(id, url), PlayHandle.Podcast()))

    private fun downloader(
        enabled: Boolean = true,
        allowedOnNetwork: Boolean = true,
        settleTimeoutMs: Long = 10_000L,
        fetchesAudioOnly: (PlayableItem) -> Boolean = { true },
    ) = QueueAutoDownloader(
        queue = queue,
        downloads = downloads,
        scope = CoroutineScope(dispatcher),
        isEnabled = { enabled },
        isAllowedOnThisNetwork = { allowedOnNetwork },
        fetchesAudioOnly = fetchesAudioOnly,
        settleTimeoutMs = settleTimeoutMs,
    )

    @Test
    fun `every queued item has its audio fetched`() = runTest(dispatcher) {
        downloader().start()
        queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
        advanceUntilIdle()

        assertEquals(listOf("a" to true, "b" to true), downloads.requested.map { it.first.value to it.second })
    }

    @Test
    fun `a group is fetched only once you say yes, and a single item as before`() = runTest(dispatcher) {
        val choices = MutableStateFlow(mapOf("album:a" to GroupDownload.ASK))
        QueueAutoDownloader(
            queue = queue,
            downloads = downloads,
            scope = CoroutineScope(dispatcher),
            isEnabled = { true },
            isAllowedOnThisNetwork = { true },
            groupAllows = { choices.value[it] == GroupDownload.YES },
            groupChoicesChanged = choices,
        ).start()
        val album = QueueGroup("album:a", "An album")
        queue.value = QueueSnapshot(
            listOf(entry("single"), entry("t1").copy(group = album), entry("t2").copy(group = album)),
        )
        advanceUntilIdle()

        assertEquals(listOf("single"), downloads.requested.map { it.first.value })

        choices.value = mapOf("album:a" to GroupDownload.YES)
        advanceUntilIdle()

        assertEquals(listOf("single", "t1", "t2"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `what the queue fetches is marked automatic, so the Wi-Fi only setting applies to its retries`() =
        runTest(dispatcher) {
            downloader().start()
            queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
            advanceUntilIdle()

            assertEquals(listOf("a", "b"), downloads.automatic.map { it.value })
        }

    @Test
    fun `it asks for audio only, never the full media`() = runTest(dispatcher) {
        downloader().start()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()

        assertTrue("auto-downloads must be audio-only", downloads.requested.all { it.second })
    }

    @Test
    fun `nothing is fetched when the setting is off`() = runTest(dispatcher) {
        downloader(enabled = false).start()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()

        assertTrue(downloads.requested.isEmpty())
    }

    @Test
    fun `nothing is fetched on a disallowed network`() = runTest(dispatcher) {
        downloader(allowedOnNetwork = false).start()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()

        assertTrue(downloads.requested.isEmpty())
    }

    private class Phone(
        var enabled: Boolean = true,
        var wifiOnly: Boolean = true,
        var metered: Boolean = true,
    ) {
        fun window() = FetchWindow(enabled, wifiOnly, metered)
    }

    private fun downloaderOn(phone: Phone, window: MutableStateFlow<FetchWindow>) = QueueAutoDownloader(
        queue = queue,
        downloads = downloads,
        scope = CoroutineScope(dispatcher),
        isEnabled = { phone.enabled },
        isAllowedOnThisNetwork = { FetchWindow.networkAllows(phone.wifiOnly, phone.metered) },
        fetchWindow = window,
    )

    @Test
    fun `joining an unmetered network starts the downloads that were waiting`() = runTest(dispatcher) {
        val phone = Phone(wifiOnly = true, metered = true)
        val window = MutableStateFlow(phone.window())
        downloaderOn(phone, window).start()
        queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
        advanceUntilIdle()
        assertTrue("nothing on mobile data", downloads.requested.isEmpty())

        phone.metered = false
        window.value = phone.window()
        advanceUntilIdle()

        assertEquals(listOf("a", "b"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `switching Wi-Fi only off starts the downloads that were waiting`() = runTest(dispatcher) {
        val phone = Phone(wifiOnly = true, metered = true)
        val window = MutableStateFlow(phone.window())
        downloaderOn(phone, window).start()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()
        assertTrue(downloads.requested.isEmpty())

        phone.wifiOnly = false
        window.value = phone.window()
        advanceUntilIdle()

        assertEquals(listOf("a"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `switching automatic downloads on starts the downloads that were waiting`() = runTest(dispatcher) {
        val phone = Phone(enabled = false, wifiOnly = false, metered = false)
        val window = MutableStateFlow(phone.window())
        downloaderOn(phone, window).start()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()
        assertTrue(downloads.requested.isEmpty())

        phone.enabled = true
        window.value = phone.window()
        advanceUntilIdle()

        assertEquals(listOf("a"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `a change that leaves fetching refused fetches nothing`() = runTest(dispatcher) {
        val phone = Phone(wifiOnly = true, metered = true)
        val window = MutableStateFlow(phone.window())
        downloaderOn(phone, window).start()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()

        phone.wifiOnly = true
        phone.metered = true
        window.value = phone.window().copy(enabled = false)
        advanceUntilIdle()

        assertTrue(downloads.requested.isEmpty())
    }

    @Test
    fun `the line that starts a pass because fetching became allowed says why, with the inputs`() =
        runTest(dispatcher) {
            val lines = mutableListOf<String>()
            val previous = Diag.sink
            Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "download") lines += message }
            try {
                val phone = Phone(wifiOnly = true, metered = true)
                val window = MutableStateFlow(phone.window())
                downloaderOn(phone, window).start()
                queue.value = QueueSnapshot(listOf(entry("a")))
                advanceUntilIdle()

                phone.metered = false
                window.value = phone.window()
                advanceUntilIdle()
            } finally {
                Diag.sink = previous
            }

            val said = lines.single { it.contains("fetching became allowed") }
            assertTrue(said, said.contains("the phone joined an unmetered network"))
            assertTrue(said, said.contains("enabled=true wifiOnly=true metered=false"))
        }

    @Test
    fun `an item already downloaded is not fetched again`() = runTest(dispatcher) {
        downloads.download(item("a"), audioOnly = true)
        downloads.requested.clear()

        downloader().start()
        queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
        advanceUntilIdle()

        assertEquals(listOf("b"), downloads.requested.map { it.first.value })
    }

    /**
     * The bug this replaces: a video queued from search carries no `mediaUrl` (its stream
     * isn't resolved yet), so the old `mediaUrl == null` skip meant it never got its audio —
     * and the "picked up on a later queue change" fallback never fired if nothing changed.
     */
    @Test
    fun `a video with no resolved stream is fetched via its watch url`() = runTest(dispatcher) {
        downloader().start()
        val watch = HttpUrl.of("https://www.youtube.com/watch?v=abc12345678")
        val video = PlayableItem(item("vid", url = null), PlayHandle.Video(watch))
        queue.value = QueueSnapshot(listOf(QueueEntry(video)))
        advanceUntilIdle()

        assertEquals(listOf(MediaItemId("vid") to true), downloads.requested)
    }

    @Test
    fun `the watch url is what gets handed to the downloader`() = runTest(dispatcher) {
        downloader().start()
        val watch = HttpUrl.of("https://www.youtube.com/watch?v=abc12345678")
        // A stale resolved stream must not win over the stable watch URL.
        val stale = item("vid", url = "https://rr1.googlevideo.com/expired")
        queue.value = QueueSnapshot(listOf(QueueEntry(PlayableItem(stale, PlayHandle.Video(watch)))))
        advanceUntilIdle()

        assertEquals(watch, downloads.lastItem?.fetchUrl)
    }

    @Test
    fun `a podcast with nothing fetchable yet is skipped`() = runTest(dispatcher) {
        downloader().start()
        queue.value = QueueSnapshot(listOf(entry("no-url", url = null)))
        advanceUntilIdle()

        assertTrue(downloads.requested.isEmpty())
    }

    @Test
    fun `an already-local video is not fetched`() = runTest(dispatcher) {
        downloader().start()
        val local = PlayableItem(item("local"), PlayHandle.LocalVideo("/tmp/v.mkv"))
        queue.value = QueueSnapshot(listOf(QueueEntry(local)))
        advanceUntilIdle()

        assertTrue(downloads.requested.isEmpty())
    }

    /**
     * The bug from the 2026-07-28 reports: two members-only videos in a 59-item queue were
     * re-attempted on every queue change, on every launch, for days.
     */
    @Test
    fun `a permanently-failed item is never retried`() = runTest(dispatcher) {
        downloads.setFailed(MediaItemId("a"), "ERROR: [youtube] a: Join this channel to get access")
        downloader().start()
        queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
        advanceUntilIdle()

        assertEquals(listOf("b"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `a transient failure is retried`() = runTest(dispatcher) {
        downloads.setFailed(MediaItemId("a"), "Unable to connect: timeout")
        downloader().start()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()

        assertEquals(listOf("a"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `an item the download manager gave up on is asked for once more this session, and no more`() =
        runTest(dispatcher) {
            downloader().start()
            repeat(5) { round ->
                downloads.setFailed(MediaItemId("a"), "Unable to connect: timeout")
                queue.value = QueueSnapshot(listOf(entry("a"), entry("pad$round")))
                advanceUntilIdle()
            }

            assertEquals(1, downloads.requested.count { it.first.value == "a" })
        }

    @Test
    fun `a failed item waiting on a disallowed network keeps its retries`() = runTest(dispatcher) {
        var asked = 0
        var dropsAfterTheFirstQuestion = true
        repeat(3) { round -> downloads.download(item("pad$round"), audioOnly = true) }
        downloads.requested.clear()
        downloads.setFailed(MediaItemId("a"), "Unable to connect: timeout")
        QueueAutoDownloader(
            queue = queue,
            downloads = downloads,
            scope = CoroutineScope(dispatcher),
            isEnabled = { true },
            isAllowedOnThisNetwork = { !dropsAfterTheFirstQuestion || asked++ % 2 == 0 },
            maxParallel = 1,
        ).start()
        repeat(3) { round ->
            queue.value = QueueSnapshot(listOf(entry("a"), entry("pad$round")))
            advanceUntilIdle()
        }
        assertTrue(downloads.requested.isEmpty())

        dropsAfterTheFirstQuestion = false
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()

        assertEquals(listOf("a"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `the network is asked about only before a fetch, not for every item a pass passes over`() = runTest(
        dispatcher
    ) {
        var networkAsked = 0
        QueueAutoDownloader(
            queue = queue,
            downloads = downloads,
            scope = CoroutineScope(dispatcher),
            isEnabled = { true },
            isAllowedOnThisNetwork = {
                networkAsked++
                true
            },
            groupAllows = { false },
        ).start()
        val peep = QueueGroup("shuffle:peep", "Peep Show")
        downloads.download(item("done"), audioOnly = true)
        downloads.requested.clear()

        queue.value = QueueSnapshot((1..5_000).map { entry("p$it").copy(group = peep) } + entry("done") + entry("new"))
        advanceUntilIdle()

        assertEquals(listOf("new"), downloads.requested.map { it.first.value })
        assertTrue("asked $networkAsked times for one fetch", networkAsked <= 2)
    }

    @Test
    fun `a big held-back group is one summary line, not a line per item`() = runTest(dispatcher) {
        val lines = mutableListOf<String>()
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> if ("not fetching" in message) lines += message }
        QueueAutoDownloader(
            queue = queue,
            downloads = downloads,
            scope = CoroutineScope(dispatcher),
            isEnabled = { true },
            isAllowedOnThisNetwork = { true },
            groupAllows = { false },
        ).start()
        val peep = QueueGroup("shuffle:peep", "Peep Show")

        queue.value = QueueSnapshot((1..300).map { entry("p$it").copy(group = peep) })
        advanceUntilIdle()
        val more = (1..300).map { entry("p$it").copy(group = peep) } + entry("extra").copy(group = peep)
        queue.value = QueueSnapshot(more)
        advanceUntilIdle()

        Diag.sink = previous
        assertEquals(2, lines.size)
        assertTrue(lines.first().contains("300 item(s)") && lines.first().contains("\"Peep Show\" 300"))
    }

    /**
     * The reason a permanently-failed item is skipped does not change between passes, and
     * the report buffer is bounded: three such videos repeated theirs on every queue change
     * and took 14% of a 387-event report (0.1.229) saying nothing new.
     */
    @Test
    fun `a permanent failure is explained once, however many passes it survives`() = runTest(dispatcher) {
        val lines = mutableListOf<String>()
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> if ("not fetching" in message) lines += message }

        downloads.setFailed(MediaItemId("a"), "ERROR: [youtube] a: Join this channel to get access")
        downloader().start()
        repeat(5) {
            queue.value = QueueSnapshot(listOf(entry("a"), entry("b$it")))
            testScheduler.advanceUntilIdle()
        }

        Diag.sink = previous
        assertEquals(1, lines.size)
    }

    /**
     * A manager whose downloads START and never finish — the shape that matters here, and one
     * [FakeDownloadManager] cannot produce because its downloads complete instantly. Parking an
     * item as Downloading up front does not work either: the downloader SKIPS anything already
     * in flight, so it would never wait on it at all.
     */
    private class NeverSettles : com.dewijones92.totum.data.download.DownloadManager by FakeDownloadManager() {
        val started = mutableListOf<String>()
        private val states =
            MutableStateFlow<Map<MediaItemId, com.dewijones92.totum.domain.DownloadState>>(emptyMap())

        override fun observeDownloads() = states

        override suspend fun download(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?) {
            started += item.item.id.value
            states.value = states.value + (
                item.item.id to
                    com.dewijones92.totum.domain.DownloadState.Downloading(1, 100)
                )
        }
    }

    /**
     * Several at once, and never more than the lane limit.
     *
     * This replaces a strictly one-at-a-time pass (Dewi, 2026-08-31: *"background downloading
     * should work for multiple files in parallel"*). One lane was itself a fix — report 0.1.313
     * caught nine downloads running together, each crawling — so the limit is the point, not the
     * parallelism: enough lanes that a queue drains in reasonable time, few enough that they do not
     * saturate the connection playback is streaming over.
     */
    @Test
    fun `downloads run in parallel, up to the lane limit`() = runTest(dispatcher) {
        val manager = NeverSettles()
        queue.value = QueueSnapshot(entries = listOf(entry("a"), entry("b"), entry("c"), entry("d")))

        QueueAutoDownloader(
            queue = queue,
            downloads = manager,
            scope = CoroutineScope(dispatcher),
            isEnabled = { true },
            isAllowedOnThisNetwork = { true },
            settleTimeoutMs = Long.MAX_VALUE,
            maxParallel = 3,
        ).start()
        // runCurrent, NOT advanceUntilIdle: advancing virtual time would fire the settle
        // timeout and let the fourth start, which is the very thing being ruled out.
        runCurrent()

        assertEquals(listOf("a", "b", "c"), manager.started)
    }

    /** One lane is still one lane — the limit has to be honoured downwards as well as up. */
    @Test
    fun `a single lane still means one at a time`() = runTest(dispatcher) {
        val manager = NeverSettles()
        queue.value = QueueSnapshot(entries = listOf(entry("a"), entry("b"), entry("c")))

        QueueAutoDownloader(
            queue = queue,
            downloads = manager,
            scope = CoroutineScope(dispatcher),
            isEnabled = { true },
            isAllowedOnThisNetwork = { true },
            settleTimeoutMs = Long.MAX_VALUE,
            maxParallel = 1,
        ).start()
        runCurrent()

        assertEquals(listOf("a"), manager.started)
    }

    /**
     * The gate is read before EVERY item, not once at the top of the pass.
     *
     * Read once, a queue that started downloading on Wi-Fi carried on over mobile data for as long
     * as the pass took -- and a pass is the whole queue, so on a long one that is every remaining
     * item. The same read also governs the setting: turning automatic downloads off mid-pass has to
     * stop the pass, not the next one.
     */
    @Test
    fun `dropping onto a disallowed network stops the pass part-way`() = runTest(dispatcher) {
        var allowed = true
        val real = FakeDownloadManager()
        val flips = object : com.dewijones92.totum.data.download.DownloadManager by real {
            override suspend fun download(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?) {
                real.download(item, audioOnly)
                allowed = false
            }
        }

        QueueAutoDownloader(
            queue = queue,
            downloads = flips,
            scope = CoroutineScope(dispatcher),
            isEnabled = { true },
            isAllowedOnThisNetwork = { allowed },
            maxParallel = 1,
        ).start()
        queue.value = QueueSnapshot(entries = listOf(entry("a"), entry("b"), entry("c")))
        advanceUntilIdle()

        assertEquals(listOf("a"), real.requested.map { it.first.value })
    }

    /**
     * A download that never settles must cost minutes, not the session.
     *
     * Waiting is what makes this sequential, so waiting is now the thing that could break it:
     * one item whose flow never reaches a terminal state would otherwise hold every remaining
     * item for the life of the process — strictly worse than the parallelism it replaced.
     */
    @Test
    fun `a download that never settles does not wedge the queue`() = runTest(dispatcher) {
        val manager = NeverSettles()
        queue.value = QueueSnapshot(entries = listOf(entry("a"), entry("b")))

        QueueAutoDownloader(
            queue = queue,
            downloads = manager,
            scope = CoroutineScope(dispatcher),
            isEnabled = { true },
            isAllowedOnThisNetwork = { true },
            settleTimeoutMs = 1_000L,
            maxParallel = 1,
        ).start()
        advanceUntilIdle()

        assertEquals(listOf("a", "b"), manager.started)
    }

    /**
     * A torrent has no audio-only fetch — the home server's audio is a live HLS playlist — so
     * `audioOnly = true` silently fetched the whole film instead. Proven on a device 2026-08-06,
     * where a torrent requested audio-only was recorded `copy=full`. A queue of films would fill
     * the phone to deliver something nobody asked for, so the automatic path leaves them alone and
     * a deliberate tap still fetches them.
     */
    @Test
    fun `an item with no audio-only fetch is left alone`() = runTest(dispatcher) {
        val film = entry("film")
        queue.value = QueueSnapshot(entries = listOf(film, entry("episode")))

        downloader(fetchesAudioOnly = { it.item.id.value != "film" }).start()
        advanceUntilIdle()

        assertEquals(
            "the film must not be fetched automatically",
            DownloadState.NotDownloaded,
            downloads.observe(MediaItemId("film")).first(),
        )
        assertEquals(
            "and the podcast beside it must still be",
            true,
            downloads.observe(MediaItemId("episode")).first() is DownloadState.Downloaded,
        )
    }

    @Test
    fun `an item that is streaming is not fetched while it streams, and is once it stops`() = runTest(dispatcher) {
        val streaming = MutableStateFlow<MediaItemId?>(MediaItemId("a"))
        QueueAutoDownloader(
            queue = queue,
            downloads = downloads,
            scope = CoroutineScope(dispatcher),
            isEnabled = { true },
            isAllowedOnThisNetwork = { true },
            playingNow = { MediaItemId("a") },
            heldWhileStreaming = streaming,
        ).start()
        queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
        advanceUntilIdle()

        assertEquals("only the one that is not streaming", listOf("b"), downloads.requested.map { it.first.value })

        streaming.value = null
        advanceUntilIdle()

        assertEquals(listOf("b", "a"), downloads.requested.map { it.first.value })
    }

    @Test
    fun `the line that holds a streaming item says why it could not be teed`() = runTest(dispatcher) {
        val lines = mutableListOf<String>()
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "download") lines += message }
        try {
            QueueAutoDownloader(
                queue = queue,
                downloads = downloads,
                scope = CoroutineScope(dispatcher),
                isEnabled = { true },
                isAllowedOnThisNetwork = { true },
                heldWhileStreaming = MutableStateFlow(MediaItemId("a")),
                whyNotTeeable = { id -> "no tee for ${id.value}: it plays as an HLS playlist" },
            ).start()
            queue.value = QueueSnapshot(listOf(entry("a")))
            advanceUntilIdle()
        } finally {
            Diag.sink = previous
        }

        val hold = lines.singleOrNull { it.contains("not fetching \"a\" while it streams") }
        assertTrue("one hold line expected, got $lines", hold != null)
        assertTrue(
            "the hold line must carry the tee verdict: $hold",
            hold!!.contains("no tee for a: it plays as an HLS playlist")
        )
    }

    private fun besideDownloader(beside: MutableStateFlow<BesideStream?>, held: MutableStateFlow<MediaItemId?>) =
        QueueAutoDownloader(
            queue = queue,
            downloads = downloads,
            scope = CoroutineScope(dispatcher),
            isEnabled = { true },
            isAllowedOnThisNetwork = { true },
            playingNow = { MediaItemId("a") },
            heldWhileStreaming = held,
            besideItsStream = beside,
        )

    @Test
    fun `a video playing over HLS has its audio fetched while it plays, and the line says it is on purpose and why`() =
        runTest(dispatcher) {
            val lines = mutableListOf<String>()
            val previous = Diag.sink
            Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "download") lines += message }
            try {
                besideDownloader(
                    MutableStateFlow(BesideStream(MediaItemId("a"), "it plays as a YouTube HLS playlist [route=hls]")),
                    MutableStateFlow(null),
                ).start()
                queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
                advanceUntilIdle()
            } finally {
                Diag.sink = previous
            }

            assertEquals(
                "the playing item is fetched first, beside its stream",
                listOf("a", "b"),
                downloads.requested.map { it.first.value },
            )
            val said = lines.filter { it.contains("beside its stream") }
            assertEquals("said once: $lines", 1, said.size)
            assertTrue(said.single(), said.single().contains("fetching \"a\" beside its stream, on purpose"))
            assertTrue(said.single(), said.single().contains("[route=hls]"))
            assertTrue("no hold line for it: $lines", lines.none { it.contains("not fetching \"a\" while it streams") })
        }

    @Test
    fun `an item that is held while it streams is never announced as fetched beside its stream`() =
        runTest(dispatcher) {
            val lines = mutableListOf<String>()
            val previous = Diag.sink
            Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "download") lines += message }
            try {
                besideDownloader(MutableStateFlow(null), MutableStateFlow(MediaItemId("a"))).start()
                queue.value = QueueSnapshot(listOf(entry("a"), entry("b")))
                advanceUntilIdle()
            } finally {
                Diag.sink = previous
            }

            assertEquals(listOf("b"), downloads.requested.map { it.first.value })
            assertTrue(lines.toString(), lines.none { it.contains("beside its stream") })
            assertTrue(lines.toString(), lines.any { it.contains("not fetching \"a\" while it streams") })
        }

    @Test
    fun `an item held while its play is set up is fetched once its route is known to be HLS`() =
        runTest(dispatcher) {
            val held = MutableStateFlow<MediaItemId?>(MediaItemId("a"))
            val beside = MutableStateFlow<BesideStream?>(null)
            besideDownloader(beside, held).start()
            queue.value = QueueSnapshot(listOf(entry("a")))
            advanceUntilIdle()
            assertEquals(
                "held while the route is not known",
                emptyList<String>(),
                downloads.requested.map { it.first.value }
            )

            held.value = null
            beside.value = BesideStream(MediaItemId("a"), "HLS [route=hls]")
            advanceUntilIdle()

            assertEquals(listOf("a"), downloads.requested.map { it.first.value })
        }

    @Test
    fun `a streaming item that leaves the queue is not fetched when it stops`() = runTest(dispatcher) {
        val streaming = MutableStateFlow<MediaItemId?>(MediaItemId("a"))
        QueueAutoDownloader(
            queue = queue,
            downloads = downloads,
            scope = CoroutineScope(dispatcher),
            isEnabled = { true },
            isAllowedOnThisNetwork = { true },
            heldWhileStreaming = streaming,
        ).start()
        queue.value = QueueSnapshot(listOf(entry("a")))
        advanceUntilIdle()
        queue.value = QueueSnapshot(listOf(entry("b")))
        streaming.value = null
        advanceUntilIdle()

        assertEquals(listOf("b"), downloads.requested.map { it.first.value })
    }
}
