package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.cli.serve.AskServer
import com.dewijones92.totum.cli.serve.Brain
import com.dewijones92.totum.data.ask.AskAnswer
import com.dewijones92.totum.data.ask.AskRequest
import com.dewijones92.totum.data.ask.VetAnswer
import com.dewijones92.totum.data.ask.VetRequest
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetPlaysAnswer
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetsJson
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TargetPlaysRouteTest {

    private val dir = Files.createTempDirectory("plays-route").toFile()
    private val player = RecordingPlayer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val keeper = PlayJournalKeeper.open(File(dir, "plays.jsonl"))
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private val source = TargetSource { listOf(FoundTarget(speaker("bar")) { TargetKit(player, ConnectingLink()) }) }
    private val decks = TargetDecks(dir, scope, sounds, listOf(source), plays = keeper, playLookEveryMs = LOOK_EVERY_MS)
    private val routes = TargetRoutes(decks)
    private val brain = object : Brain {
        override suspend fun suggest(request: AskRequest): AskAnswer = AskAnswer(emptyList())
        override suspend fun vet(request: VetRequest): VetAnswer = VetAnswer(emptyList())
    }
    private val ask = AskServer(brain, scope, more = listOf(routes))
    private val main = ask.start(0)
    private val loopback = ask.startLoopback(0, routes)
    private val http = OkHttpClient()

    /** Until then the Pi only learns what plays already, so a play that begins meanwhile is not a new one. */
    @Before
    fun waitForTheFirstLook() = eventually("the first look") { decks.looks > 0 }

    @After
    fun stop() {
        main.stop(0)
        loopback.stop(0)
        scope.cancel()
    }

    private fun call(server: HttpServer, method: String, path: String, body: String? = null): Pair<Int, String> {
        val request = Request.Builder().url("http://127.0.0.1:${server.address.port}$path")
            .method(method, body?.toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(request).execute().use { it.code to it.body.string() }
    }

    private fun queue(vararg items: String) = TargetsJson.encodeToString(
        TargetQueueRequest.serializer(),
        TargetQueueRequest(items.map(::podcastItem), QueueMode.REPLACE),
    )

    private fun plays(server: HttpServer, query: String = "?after=0"): TargetPlaysAnswer {
        val (code, text) = call(server, "GET", "/targets/plays$query")
        assertEquals(text, 200, code)
        return TargetsJson.decodeFromString(TargetPlaysAnswer.serializer(), text)
    }

    private fun eventually(what: String, check: () -> Boolean) {
        val until = System.currentTimeMillis() + 5_000
        while (!check()) {
            check(System.currentTimeMillis() < until) { "gave up waiting for: $what" }
            Thread.sleep(20)
        }
    }

    @Test
    fun `a queue the phone sends shows in the play log with the device's label`() {
        call(main, "POST", "/targets/queue?id=bar", queue("a"))

        val answer = plays(main)

        assertEquals(listOf("a"), answer.plays.map { it.item.itemId })
        assertEquals("bar", answer.plays.single().targetId)
        assertTrue(answer.plays.single().label, answer.plays.single().label.contains("LG soundbar"))
        assertEquals(1L, answer.latest)
    }

    @Test
    fun `after skips what the caller already has and the head is asked for with no after`() {
        call(main, "POST", "/targets/queue?id=bar", queue("a"))
        call(main, "POST", "/targets/queue?id=bar", queue("b"))

        assertEquals(listOf("b"), plays(main, "?after=1").plays.map { it.item.itemId })
        val head = plays(main, "")
        assertEquals(emptyList<String>(), head.plays.map { it.item.itemId })
        assertEquals(2L, head.latest)
    }

    @Test
    fun `an after that is not a number is a 400`() {
        val (code, text) = call(main, "GET", "/targets/plays?after=soon")

        assertEquals(400, code)
        assertTrue(text, text.contains("whole number"))
    }

    @Test
    fun `only a GET reads the log`() {
        assertEquals(404, call(main, "POST", "/targets/plays", "{}").first)
        assertEquals(404, call(main, "DELETE", "/targets/plays").first)
    }

    @Test
    fun `a server with no journal answers 404 as an older one does`() {
        val bare = TargetRoutes(TargetDecks(dir, scope, sounds, listOf(source)))
        val server = AskServer(brain, scope, more = listOf(bare)).start(0)
        try {
            assertEquals(404, call(server, "GET", "/targets/plays?after=0").first)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `the loopback listener on 8772 answers the same log as the main one`() {
        call(loopback, "POST", "/targets/queue?id=bar", queue("a"))

        assertEquals(plays(main), plays(loopback))
        assertEquals(listOf("a"), plays(loopback).plays.map { it.item.itemId })
    }

    @Test
    fun `a play that begins with nobody reading and nobody sending is logged by the Pi's own look`() = runBlocking {
        val deck = decks.deck("bar") ?: error("no bar")
        letThePiLook()

        deck.enqueue(TargetQueueRequest(listOf(podcastItem("a")), QueueMode.REPLACE))

        eventually("the Pi to log the play") { keeper.answer(0).plays.map { it.item.itemId } == listOf("a") }
    }

    @Test
    fun `the next item of a queue that moves on by itself is a play of its own`() = runBlocking {
        val deck = decks.deck("bar") ?: error("no bar")
        letThePiLook()
        deck.enqueue(TargetQueueRequest(listOf(podcastItem("a"), podcastItem("b")), QueueMode.REPLACE))
        eventually("the first item to be logged") { keeper.answer(0).plays.size == 1 }

        player.onEnded(false)

        eventually("the second item to be logged") { keeper.answer(0).plays.map { it.item.itemId } == listOf("a", "b") }
    }

    private fun logged() = keeper.answer(0).plays.map { it.item.itemId }

    private suspend fun playAndBeLogged(): TargetDeck {
        val deck = decks.deck("bar") ?: error("no bar")
        letThePiLook()
        deck.enqueue(TargetQueueRequest(listOf(podcastItem("a")), QueueMode.REPLACE))
        eventually("the play to be logged") { logged() == listOf("a") }
        return deck
    }

    @Test
    fun `a device that was stopped or paused, left alone and started again writes no new play`() = runBlocking {
        val deck = playAndBeLogged()
        player.positionMs = 30_000

        listOf(TargetAction.STOP, TargetAction.PAUSE).forEach { halt ->
            deck.control(TargetControl(halt))
            letThePiLook()
            deck.control(TargetControl(TargetAction.PLAY))
            letThePiLook()

            assertEquals("after $halt", listOf("a"), logged())
        }
    }

    @Test
    fun `an item that stood at its end and is started again is a play again`() = runBlocking {
        val deck = playAndBeLogged()
        player.positionMs = 59_900
        deck.control(TargetControl(TargetAction.PAUSE))
        letThePiLook()

        deck.control(TargetControl(TargetAction.PLAY))

        eventually("the second play to be logged") { logged() == listOf("a", "a") }
    }

    /** One look can be under way already, so the second from now on has seen all of it. */
    private fun letThePiLook() {
        val soFar = decks.looks
        eventually("two more looks") { decks.looks >= soFar + 2 }
    }

    private companion object {
        const val LOOK_EVERY_MS = 20L
    }
}
