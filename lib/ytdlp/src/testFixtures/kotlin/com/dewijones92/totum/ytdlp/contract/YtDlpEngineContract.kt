package com.dewijones92.totum.ytdlp.contract

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.SoundSelector
import com.dewijones92.totum.ytdlp.YtDlpEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream

public abstract class YtDlpEngineContract {

    protected abstract fun newEngine(): YtDlpEngine

    private lateinit var player: PlayerServer
    private lateinit var playerUrl: String

    @Before
    public fun serveAPlayer() {
        player = PlayerServer()
        playerUrl = "http://127.0.0.1:${player.port}/s/player/${UUID.randomUUID().toString().take(8)}" +
            "/player_ias.vflset/en_US/base.js"
    }

    @After
    public fun stopServing() {
        player.close()
    }

    @Test
    public fun warmUpLeavesTheEngineReadyWithItsCachesOn(): Unit = runBlocking {
        val engine = newEngine()

        engine.warmUp()

        val state = engine.engineState()
        assertTrue("warmUp must leave the engine warm: ${state.describe()}", state.warm)
        assertTrue("the solver must be built and kept: ${state.describe()}", state.solverReady)
        assertTrue("the preprocessed player cache must be on: ${state.describe()}", state.solverPlayerCache)
        assertTrue("the per-instance player caches must be shared: ${state.describe()}", state.sharedPlayerCaches)
        assertTrue("one HTTP pool must be shared: ${state.describe()}", state.networkShared)
    }

    @Test
    public fun aWarmedPlayerIsOnDiskAndASolveForItNeitherFetchesNorParsesIt(): Unit = runBlocking {
        val engine = newEngine()
        engine.warmUp()

        val warmth = engine.warmPlayer(playerUrl)

        assertTrue("warming a player must work: $warmth", warmth.ok)
        val warmed = engine.engineState()
        assertTrue("the player must be held after warming: ${warmed.describe()}", playerUrl in warmed.preprocessedPlayers)
        assertEquals("the player is fetched once, by the warming", 1, player.fetches.get())

        val solved = engine.solveN(listOf(CHALLENGE), playerUrl)

        assertTrue("the challenge must be solved: $solved", solved.containsKey(CHALLENGE))
        val after = engine.engineState()
        assertEquals("a solve for a warmed player parsed it again", warmed.playerParses, after.playerParses)
        assertEquals("a solve for a warmed player fetched it again", warmed.playerFetches, after.playerFetches)
        assertEquals("a solve for a warmed player went to the network", 1, player.fetches.get())
    }

    @Test
    public fun aSecondSolveForTheSamePlayerDoesNotFetchOrParseItAgain(): Unit = runBlocking {
        val engine = newEngine()
        engine.warmUp()
        val before = engine.engineState()

        val first = engine.solveN(listOf(CHALLENGE), playerUrl)
        val afterFirst = engine.engineState()
        val second = engine.solveN(listOf("$CHALLENGE-two"), playerUrl)
        val afterSecond = engine.engineState()

        assertTrue("the first solve must work: $first", first.containsKey(CHALLENGE))
        assertTrue("the second solve must work: $second", second.isNotEmpty())
        assertEquals("a new build is parsed once", before.playerParses + 1, afterFirst.playerParses)
        assertEquals("the second solve parsed the player again", afterFirst.playerParses, afterSecond.playerParses)
        assertEquals("the second solve fetched the player again", afterFirst.playerFetches, afterSecond.playerFetches)
        assertEquals("the player went to the network more than once", 1, player.fetches.get())
    }

    @Test
    public fun aNewEngineOverTheSameCacheFindsTheWarmedPlayerWithoutFetchingIt(): Unit = runBlocking {
        val first = newEngine()
        first.warmUp()
        assertTrue(first.warmPlayer(playerUrl).ok)

        val second = newEngine()
        second.warmUp()
        val before = second.engineState()
        val solved = second.solveN(listOf(CHALLENGE), playerUrl)

        assertTrue("the solve must work: $solved", solved.containsKey(CHALLENGE))
        assertEquals("a restart re-parsed a player the disk held", before.playerParses, second.engineState().playerParses)
        assertEquals("a restart re-fetched a player the disk held", 1, player.fetches.get())
    }

    @Test
    public fun aStoppedDownloadEndsAtOnceAndAsksForNothingMore(): Unit = runBlocking {
        SlowFileServer().use { files ->
            val dir = Files.createTempDirectory("totum-stopped").toFile()
            try {
                newEngine().download(DownloadRequest(HttpUrl.of(files.url), dir, formatId = "b"))
                    .first { it is DownloadEvent.Progress }

                assertTrue(
                    "the whole file was sent to a download nobody wanted: ${files.sent.get()} bytes",
                    files.sent.get() < SlowFileServer.SIZE,
                )
                delay(SETTLE_MS)
                val sent = files.sent.get()
                val requests = files.requests.get()
                delay(WATCH_MS)
                assertEquals("bytes went on after the stop", sent, files.sent.get())
                assertEquals("the stopped download asked again", requests, files.requests.get())
            } finally {
                dir.deleteRecursively()
            }
        }
    }

    @Test
    public fun aLinkThatKeepsMovingIsFetchedToItsEndHoweverOftenItIsCut(): Unit =
        WeakLinkServer { CUT_AFTER }.use { server ->
            newEngine().fetching(server.url(WeakLinkServer.WEAK)) { end ->
                val landed = end as? DownloadEvent.Completed ?: throw AssertionError("ended by $end")
                assertEquals(WeakLinkServer.SIZE.toLong(), landed.file.length())
                assertTrue("cut ${server.weakFetches.get()} times", server.weakFetches.get() > TRIES)
            }
        }

    @Test
    public fun aServerThatOnlyFailsEndsTheAttemptAsANetworkFailure(): Unit =
        WeakLinkServer { fetch -> CUT_AFTER.takeIf { fetch == 1 } }.use { server ->
            newEngine().fetching(server.url(WeakLinkServer.WEAK)) { end ->
                assertCutOff(end)
                assertEquals(TRIES, server.weakFetches.get())
            }
        }

    @Test
    public fun aServerThatStartsAgainAtTheBeginningIsNotAskedForEver(): Unit =
        WeakLinkServer(goesOnFromAPlace = false) { CUT_AFTER }.use { server ->
            newEngine().fetching(server.url(WeakLinkServer.WEAK)) { end ->
                assertCutOff(end)
                assertEquals(TRIES, server.weakFetches.get())
            }
        }

    @Test
    public fun aFragmentOnADeadLinkEndsTheAttemptAndIsNotLeftOut(): Unit =
        WeakLinkServer { null }.use { server ->
            newEngine().fetching(server.url("${WeakLinkServer.WEAK}.m3u8")) { end ->
                assertCutOff(end)
                assertEquals(TRIES, server.weakFetches.get())
                assertTrue("went on past the hole: ${server.asked}", WeakLinkServer.LAST !in server.asked)
            }
        }

    @Test
    public fun aFragmentThatIsGoneIsAFailureThatSaysSoAndNotAFileWithAHole(): Unit =
        WeakLinkServer { null }.use { server ->
            newEngine().fetching(server.url("${WeakLinkServer.GONE}.m3u8")) { end ->
                assertTrue("a missing fragment ended as $end", end is DownloadEvent.Failed)
                assertTrue("it must say what is missing: $end", "HTTP Error 404" in end.toString())
                assertTrue("it is not a bad link: $end", NOTHING_NEW !in end.toString())
                assertEquals(TRIES, server.asked.count { it == WeakLinkServer.GONE })
                assertTrue("went on past the hole: ${server.asked}", WeakLinkServer.LAST !in server.asked)
            }
        }

    @Test
    public fun aFileThatIsHereAlreadyIsReportedWholeAndNotFetchedAgain(): Unit =
        WeakLinkServer { WeakLinkServer.SIZE }.use { server ->
            inAFolder { dir ->
                val engine = newEngine()
                val url = server.url(WeakLinkServer.WEAK)
                val first = engine.eventsOf(url, dir)
                assertTrue("ended by ${first.last()}", first.last() is DownloadEvent.Completed)
                val fetches = server.weakFetches.get()

                val again = engine.eventsOf(url, dir)

                assertTrue("ended by ${again.last()}", again.last() is DownloadEvent.Completed)
                assertEndsWhole(WeakLinkServer.SIZE, again)
                assertEquals("it was fetched again", fetches, server.weakFetches.get())
            }
        }

    @Test
    public fun aStreamInFragmentsIsReportedWholeWhenItsLastByteIsIn(): Unit =
        WeakLinkServer { WeakLinkServer.SIZE }.use { server ->
            inAFolder { dir ->
                val events = newEngine().eventsOf(server.url("${WeakLinkServer.WEAK}.m3u8"), dir)

                assertTrue("the last fragment was not asked for", WeakLinkServer.LAST in server.asked)
                assertEndsWhole(FRAGMENTS * WeakLinkServer.SIZE, events)
            }
        }

    @Test
    public fun aSiteOfFilmsOnlyIsToldAsThatAndNoFilmIsFetchedForItsSound(): Unit =
        WeakLinkServer { WeakLinkServer.SIZE }.use { server ->
            inAFolder { dir ->
                val url = server.url(WeakLinkServer.ONLY_FILMS)
                val events = newEngine().eventsOf(url, dir, SoundSelector.byItself("en"))

                val end = events.last()
                assertEquals("$end", OfferedFormats(0, 3, 0), (end as? DownloadEvent.Failed)?.noneFitted)
                assertTrue("bytes were asked for: ${server.asked}", WeakLinkServer.FIRST !in server.asked)
            }
        }

    @Test
    public fun theSmallestFilmIsTheSmallestAndIsToldBeforeItsBytes(): Unit =
        WeakLinkServer { WeakLinkServer.SIZE }.use { server ->
            inAFolder { dir ->
                val url = server.url(WeakLinkServer.ONLY_FILMS)
                val events = newEngine().eventsOf(url, dir, SoundSelector.inTheSmallestFilm("en"))

                assertTrue("ended by ${events.last()}", events.last() is DownloadEvent.Completed)
                assertTrue("the wrong film: ${server.asked}", "144" in server.asked && "1080" !in server.asked)
                val chosen = events.first { it !is DownloadEvent.Started } as? DownloadEvent.Chosen
                val film = checkNotNull(chosen) { "not told first: $events" }.format
                assertEquals(Carries.FILM to 144, film.carries to film.height)
                assertEquals("avc1.42001e" to "mp4a.40.2", film.videoCodec to film.audioCodec)
                assertEquals(OfferedFormats(0, 3, 0), chosen.offered)
                assertEquals("it is told once", 1, events.count { it is DownloadEvent.Chosen })
            }
        }

    @Test
    public fun aSoundByItselfIsTakenAndToldAsOne(): Unit =
        WeakLinkServer { WeakLinkServer.SIZE }.use { server ->
            inAFolder { dir ->
                val url = server.url(WeakLinkServer.FILMS_AND_SOUND)
                val events = newEngine().eventsOf(url, dir, SoundSelector.byItself("en"))

                assertTrue("ended by ${events.last()}", events.last() is DownloadEvent.Completed)
                val chosen = events.filterIsInstance<DownloadEvent.Chosen>().single()
                assertEquals(Carries.SOUND to "en", chosen.format.carries to chosen.format.language)
                assertEquals(null, chosen.format.videoCodec)
                assertEquals(OfferedFormats(1, 0, 3), chosen.offered)
                assertTrue("only the sound is fetched: ${server.asked}", "sound" in server.asked)
            }
        }

    private class PlayerServer {
        val fetches = AtomicInteger()
        private val socket = ServerSocket(0, BACKLOG, InetAddress.getByName("127.0.0.1"))
        val port: Int = socket.localPort
        private val body: ByteArray = GZIPInputStream(
            checkNotNull(PlayerServer::class.java.classLoader?.getResourceAsStream(FIXTURE)) { "no $FIXTURE" },
        ).use { input -> ByteArrayOutputStream().also { input.copyTo(it) }.toByteArray() }

        init {
            Thread {
                while (!socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    Thread { answer(client) }.apply { isDaemon = true }.start()
                }
            }.apply { isDaemon = true }.start()
        }

        private fun answer(client: java.net.Socket) = client.use {
            val reader = it.getInputStream().bufferedReader()
            val request = reader.readLine().orEmpty()
            while (reader.readLine().orEmpty().isNotEmpty()) continue
            if (request.startsWith("GET")) fetches.incrementAndGet()
            val head = "HTTP/1.1 200 OK\r\nContent-Type: application/javascript\r\n" +
                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
            it.getOutputStream().apply {
                write(head.toByteArray())
                write(body)
                flush()
            }
        }

        fun close() = socket.close()
    }

    private companion object {
        const val FIXTURE = "player-1f293754.js.gz"
        const val CHALLENGE = "Ab1cdEfGhIjKlMn-"
        const val BACKLOG = 16
        const val SETTLE_MS = 1_000L
        const val WATCH_MS = 3_000L
        const val CUT_AFTER = 60_000
        const val TRIES = 4
        const val FRAGMENTS = 3
    }
}
