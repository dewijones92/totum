package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.cli.serve.AskServer
import com.dewijones92.totum.cli.serve.Brain
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.AskAnswer
import com.dewijones92.totum.data.ask.AskRequest
import com.dewijones92.totum.data.ask.VetAnswer
import com.dewijones92.totum.data.ask.VetRequest
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsClient
import com.dewijones92.totum.data.targets.DevicePlacesAsk
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetPlaysAnswer
import com.dewijones92.totum.data.targets.TargetQueueRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class TargetPlacesRouteTest {

    private val dir = Files.createTempDirectory("places-route").toFile()
    private val player = RecordingPlayer().apply { durationMs = 3_600_000 }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private val source = TargetSource { listOf(FoundTarget(speaker("bar")) { TargetKit(player, ConnectingLink()) }) }
    private val brain = object : Brain {
        override suspend fun suggest(request: AskRequest): AskAnswer = AskAnswer(emptyList())
        override suspend fun vet(request: VetRequest): VetAnswer = VetAnswer(emptyList())
    }
    private val said = CopyOnWriteArrayList<String>()
    private val decks = TargetDecks(
        dir,
        scope,
        sounds,
        listOf(source),
        plays = PlayJournalKeeper.open(File(dir, "plays.jsonl")),
        places = DevicePlacesKeeper.open(File(dir, "places.jsonl")),
    )
    private val server = AskServer(brain, scope, more = listOf(TargetRoutes(decks))).start(0)
    private val pi = TargetsClient(OkHttpClient(), "http://127.0.0.1:${server.address.port}") { "token" }

    @After
    fun stop() {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
        server.stop(0)
        scope.cancel()
    }

    private fun <T> HomeAnswer<T>.ok(): T = when (this) {
        is HomeAnswer.Ok -> value
        is HomeAnswer.No -> error("the Pi said no: $httpCode $reason")
    }

    private suspend fun asked(ask: DevicePlacesAsk?): TargetPlaysAnswer = pi.playsAndPlaces(0, ask).ok()

    private suspend fun idsFor(phoneId: String, after: Long): List<String>? =
        asked(DevicePlacesAsk(phoneId, after)).places?.places?.map { it.itemId }

    @Test
    fun `a queue the phone sends brings back the place under the same item and the same phone`() = runBlocking {
        Diag.sink = Diag.Sink { _, _, message, _ -> said += message }
        val item = podcastItem("a").copy(itemId = "https://feed.test/ep 1?x=a&b")
        val sent = TargetQueueRequest(listOf(item), QueueMode.REPLACE, from = Requester("phone-id-1", "My phone"))
        pi.queue("bar", sent).ok()
        player.positionMs = 2_400_000
        pi.control("bar", TargetControl(TargetAction.PAUSE)).ok()

        val mine = checkNotNull(asked(DevicePlacesAsk("phone-id-1", 0)).places)

        assertEquals(listOf(item.itemId to 2_400_000L), mine.places.map { it.itemId to it.positionMs })
        assertEquals("nothing new", emptyList<String>(), idsFor("phone-id-1", mine.latest))
        assertEquals("not another phone's", emptyList<String>(), idsFor("phone-id-2", 0))
        assertTrue("the id is in no log line", said.none { "phone-id" in it })
    }

    @Test
    fun `a phone that does not ask for places is not sent any`() = runBlocking {
        assertNull(asked(null).places)
    }
}
