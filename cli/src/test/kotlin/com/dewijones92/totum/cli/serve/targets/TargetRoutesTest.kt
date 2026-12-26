package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.domain.RepeatMode
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.file.Files

class TargetRoutesTest {

    private val player = RecordingPlayer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val decks = TargetDecks(
        Files.createTempDirectory("target-routes").toFile(),
        scope,
        TargetSounds { item, _ -> "https://sound/${item.item.id.value}" },
        listOf(TargetSource { listOf(FoundTarget(speaker("bar")) { TargetKit(player, ConnectingLink()) }) }),
    )
    private val routes = TargetRoutes(decks)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            exchange.use { routes.handle(it, it.requestMethod, it.requestURI.path.trimEnd('/')) }
        }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"
    private val http = OkHttpClient()

    @After
    fun stop() {
        server.stop(0)
        scope.cancel()
    }

    private fun call(method: String, path: String, body: String? = null): Pair<Int, String> {
        val request = Request.Builder().url(base + path)
            .method(method, body?.toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(request).execute().use { it.code to it.body.string() }
    }

    private fun queue(items: List<String>) = TargetsJson.encodeToString(
        TargetQueueRequest.serializer(),
        TargetQueueRequest(items.map(::podcastItem), QueueMode.REPLACE),
    )

    private fun control(c: TargetControl) = TargetsJson.encodeToString(TargetControl.serializer(), c)

    private fun stateOf(text: String) = TargetsJson.decodeFromString(TargetState.serializer(), text)

    private fun refusedStateOf(text: String) =
        stateOf(TargetsJson.parseToJsonElement(text).jsonObject.getValue("state").toString())

    @Test
    fun `it answers for the four target paths and nothing else`() {
        assertTrue(routes.handles("/targets"))
        assertTrue(routes.handles("/targets/queue"))
        assertTrue(routes.handles("/targets/control"))
        assertTrue(routes.handles("/targets/plays"))
        assertFalse(routes.handles("/targets/other"))
        assertFalse(routes.handles("/jellyfin/browse"))
    }

    @Test
    fun `the list names every target with its queue`() {
        val (code, text) = call("GET", "/targets")

        assertEquals(200, code)
        val answer = TargetsJson.decodeFromString(TargetsAnswer.serializer(), text)
        assertEquals(listOf("bar"), answer.targets.map { it.target.id })
    }

    @Test
    fun `a queue sent to a target starts playing and the answer is its new state`() {
        val (code, text) = call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))

        assertEquals(200, code)
        val state = stateOf(text)
        assertTrue(state.playing)
        assertEquals(2, state.entries.size)
        assertEquals(listOf("https://sound/a"), player.requests.map { it.url })
    }

    @Test
    fun `a queue with nothing playable is a 422 carrying the reason, not a 200`() {
        val (code, text) = call("POST", "/targets/queue?id=bar", queue(emptyList()))

        assertEquals(422, code)
        assertTrue(text, text.contains("Nothing in that was playable"))
        assertTrue(player.requests.isEmpty())
    }

    @Test
    fun `a control reaches the deck and shows in the state it returns`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a")))

        val (code, text) = call(
            "POST",
            "/targets/control?id=bar",
            control(TargetControl(TargetAction.VOLUME, volume = 30))
        )

        assertEquals(200, code)
        assertEquals(30, stateOf(text).volume)
        assertEquals(30, player.volume)
    }

    @Test
    fun `without an id it asks which target`() {
        val (code, text) = call("POST", "/targets/queue", queue(listOf("a")))

        assertEquals(400, code)
        assertTrue(text, text.contains("which target"))
    }

    @Test
    fun `an unknown target is a 404 that names it`() {
        val (code, text) = call("POST", "/targets/control?id=sofa", control(TargetControl(TargetAction.PAUSE)))

        assertEquals(404, code)
        assertTrue(text, text.contains("No target sofa"))
    }

    @Test
    fun `a body that is not a request is a 400 and starts nothing`() {
        val (code, text) = call("POST", "/targets/queue?id=bar", "{nonsense")

        assertEquals(400, code)
        assertTrue(text, text.contains("unreadable"))
        assertTrue(player.requests.isEmpty())
    }

    @Test
    fun `only a GET lists and only a POST acts`() {
        assertEquals(404, call("PUT", "/targets/queue?id=bar", queue(listOf("a"))).first)
        assertEquals(404, call("GET", "/targets/control?id=bar").first)
        assertEquals(404, call("DELETE", "/targets").first)
    }

    @Test
    fun `a queue request can ask for a repeat, the answer and the list both show it`() {
        val body = TargetsJson.encodeToString(
            TargetQueueRequest.serializer(),
            TargetQueueRequest(listOf(podcastItem("a")), QueueMode.PLAY, repeat = RepeatMode.ONE),
        )

        val (code, text) = call("POST", "/targets/queue?id=bar", body)

        assertEquals(200, code)
        assertEquals(RepeatMode.ONE, stateOf(text).repeat)
        val listed = TargetsJson.decodeFromString(TargetsAnswer.serializer(), call("GET", "/targets").second)
        assertEquals(RepeatMode.ONE, listed.targets.single().repeat)
        assertTrue(call("GET", "/targets").second.contains("\"repeat\":\"ONE\""))
    }

    @Test
    fun `an edit for an item that is no longer there is a 409 with the queue as it is now`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))

        val (code, text) = call(
            "POST",
            "/targets/control?id=bar",
            control(TargetControl(TargetAction.REMOVE, index = 1, itemId = "gone")),
        )

        assertEquals(409, code)
        assertTrue(text, text.contains("The queue changed"))
        assertEquals(listOf("a", "b"), refusedStateOf(text).entries.map { it.item.itemId })
        val listed = TargetsJson.decodeFromString(TargetsAnswer.serializer(), call("GET", "/targets").second)
        assertEquals(2, listed.targets.single().entries.size)
    }

    @Test
    fun `a queue request can mark its items as looping and the list says so`() {
        val body = TargetsJson.encodeToString(
            TargetQueueRequest.serializer(),
            TargetQueueRequest(listOf(podcastItem("a")), QueueMode.PLAY, loop = true),
        )

        val (code, text) = call("POST", "/targets/queue?id=bar", body)

        assertEquals(200, code)
        assertEquals(RepeatMode.OFF, stateOf(text).repeat)
        assertEquals(listOf(true), stateOf(text).entries.map { it.loop })
    }

    @Test
    fun `a repeat control changes it and a pause leaves it`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a")))

        val repeatQueue = control(TargetControl(TargetAction.REPEAT, repeat = RepeatMode.QUEUE))
        val set = call("POST", "/targets/control?id=bar", repeatQueue)
        assertEquals(RepeatMode.QUEUE, stateOf(set.second).repeat)

        val paused = call("POST", "/targets/control?id=bar", control(TargetControl(TargetAction.PAUSE)))
        assertEquals(RepeatMode.QUEUE, stateOf(paused.second).repeat)
    }

    @Test
    fun `an item Home Assistant queues shows who added it and never reports to YouTube`() {
        val home = Requester("home-assistant", "\uD83C\uDFE0 Home Assistant")
        val body = TargetsJson.encodeToString(
            TargetQueueRequest.serializer(),
            TargetQueueRequest(listOf(podcastItem("a")), QueueMode.PLAY, from = home),
        )

        val (code, text) = call("POST", "/targets/queue?id=bar", body)

        assertEquals(200, code)
        val entry = stateOf(text).entries.single()
        assertEquals("\uD83C\uDFE0 Home Assistant", entry.addedBy)
        assertFalse(entry.reportsToYouTube)
    }

    private fun listed(query: String = "") =
        TargetsJson.decodeFromString(TargetsAnswer.serializer(), call("GET", "/targets$query").second).targets.single()

    @Test
    fun `a read that sends no revision gets every entry and the deck's revision`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))

        val deck = listed()

        assertEquals(2, deck.entries.size)
        assertFalse(deck.entriesUnchanged)
        assertTrue(deck.revision > 0)
    }

    @Test
    fun `a read that names the revision the phone holds gets the place and state but no entries`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))
        val held = listed().revision
        call("POST", "/targets/control?id=bar", control(TargetControl(TargetAction.VOLUME, volume = 30)))

        val deck = listed("?have=$held@bar")

        assertTrue(deck.entriesUnchanged)
        assertTrue(deck.entries.isEmpty())
        assertEquals(held, deck.revision)
        assertEquals(0, deck.at)
        assertTrue(deck.playing)
        assertEquals(30, deck.volume)
    }

    @Test
    fun `after the queue changes the same read is answered in full with a new revision`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))
        val held = listed().revision
        val more = TargetsJson.encodeToString(
            TargetQueueRequest.serializer(),
            TargetQueueRequest(listOf(podcastItem("c")), QueueMode.END),
        )
        call("POST", "/targets/queue?id=bar", more)

        val deck = listed("?have=$held@bar")

        assertFalse(deck.entriesUnchanged)
        assertEquals(3, deck.entries.size)
        assertTrue(deck.revision != held)
    }

    @Test
    fun `a revision for another target, or one that is not a number, changes nothing`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))
        val held = listed().revision

        assertEquals(2, listed("?have=$held@sofa").entries.size)
        assertEquals(2, listed("?have=nonsense&have=x@bar").entries.size)
    }

    @Test
    fun `a control that names the revision the phone holds is answered without the entries`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))
        val held = listed().revision

        val (code, text) = call(
            "POST",
            "/targets/control?id=bar&have=$held@bar",
            control(TargetControl(TargetAction.PAUSE)),
        )

        assertEquals(200, code)
        val state = stateOf(text)
        assertTrue(state.entriesUnchanged)
        assertTrue(state.entries.isEmpty())
        assertEquals(held, state.revision)
        assertEquals(0, state.at)
        assertFalse(state.playing)
    }

    @Test
    fun `a control that changes the queue, or names an old revision, is answered in full`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b", "c")))
        val held = listed().revision
        val removing = control(TargetControl(TargetAction.EDIT, edit = QueueEdit.Remove(listOf("c"))))

        val changed = stateOf(call("POST", "/targets/control?id=bar&have=$held@bar", removing).second)
        val pause = control(TargetControl(TargetAction.PAUSE))
        val stale = stateOf(call("POST", "/targets/control?id=bar&have=$held@bar", pause).second)

        listOf(changed, stale).forEach { state ->
            assertFalse(state.entriesUnchanged)
            assertEquals(listOf("a", "b"), state.entries.map { it.item.itemId })
        }
    }

    @Test
    fun `a control from a phone that names no revision still gets every entry`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))

        val state = stateOf(call("POST", "/targets/control?id=bar", control(TargetControl(TargetAction.PAUSE))).second)

        assertEquals(2, state.entries.size)
    }

    @Test
    fun `a queue request that changes nothing the phone holds is answered without the entries`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))
        val held = listed().revision

        val state = stateOf(call("POST", "/targets/queue?id=bar&have=$held@bar", queue(listOf("a", "b"))).second)

        assertTrue(state.entriesUnchanged)
        assertEquals(held, state.revision)
    }

    @Test
    fun `a refused edit does not send the entries the phone already holds`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))
        val held = listed().revision
        val stale = control(TargetControl(TargetAction.EDIT, edit = QueueEdit.PlayInstead("b"), playingId = "b"))

        val (code, text) = call("POST", "/targets/control?id=bar&have=$held@bar", stale)

        assertEquals(409, code)
        val state = refusedStateOf(text)
        assertTrue(state.entriesUnchanged)
        assertTrue(state.entries.isEmpty())
        assertEquals(held, state.revision)
    }

    @Test
    fun `the list says which queue edits this Pi understands`() {
        val answer = TargetsJson.decodeFromString(TargetsAnswer.serializer(), call("GET", "/targets").second)

        assertEquals(QueueEdit.VERSION, answer.queueEdits)
    }

    private fun adding(id: String) = TargetsJson.encodeToString(
        TargetQueueRequest.serializer(),
        TargetQueueRequest(listOf(podcastItem(id)), QueueMode.END),
    )

    private fun naming(held: TargetState) = "have=${held.revision}@bar&mark=${held.revisionMark}@bar"

    @Test
    fun `a phone that names the mark gets only the new row from an add, an edit and a read`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b", "c")))
        val held = listed()

        val added = stateOf(call("POST", "/targets/queue?id=bar&${naming(held)}", adding("d")).second)
        val removing = control(TargetControl(TargetAction.EDIT, edit = QueueEdit.Remove(listOf("b"))))
        val removed = stateOf(call("POST", "/targets/control?id=bar&${naming(held)}", removing).second)
        val read = listed("?${naming(held)}")

        assertEquals(listOf<Int?>(1, 1, 1), listOf(added, removed, read).map { it.change?.rowsSent })
        listOf(added to "abcd", removed to "acd", read to "acd").forEach { (answer, ids) ->
            assertTrue(answer.entries.isEmpty())
            assertFalse(answer.entriesUnchanged)
            val whole = checkNotNull(answer.change?.appliedTo(held.entries))
            assertEquals(ids.map { "$it" }, whole.map { it.item.itemId })
        }
        assertEquals(listed().entries, read.change?.appliedTo(held.entries))
    }

    @Test
    fun `two phones on one device each get the change from the list they hold`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))
        val first = listed()
        call("POST", "/targets/queue?id=bar", adding("c"))
        val second = listed()
        call("POST", "/targets/queue?id=bar", adding("d"))
        val now = listed().entries

        val toFirst = checkNotNull(listed("?${naming(first)}").change)
        val toSecond = checkNotNull(listed("?${naming(second)}").change)

        assertEquals(listOf(2, 1), listOf(toFirst.rowsSent, toSecond.rowsSent))
        assertEquals(now, toFirst.appliedTo(first.entries))
        assertEquals(now, toSecond.appliedTo(second.entries))
    }

    @Test
    fun `a revision with the mark of another run of the Pi is never taken for this one's`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))
        val held = listed()

        val answer = listed("?have=${held.revision}@bar&mark=yesterday@bar")

        assertFalse(answer.entriesUnchanged)
        assertEquals(held.entries, answer.entries)
        assertEquals(held.revisionMark, answer.revisionMark)
    }

    @Test
    fun `a revision this Pi does not remember is answered in full`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))
        val held = listed()

        val answer = listed("?have=${held.revision - 1}@bar&mark=${held.revisionMark}@bar")

        assertEquals(held.entries, answer.entries)
        assertEquals(null, answer.change)
    }

    @Test
    fun `a refused edit sends no list to a phone that names the mark, and its next read gets what changed`() {
        call("POST", "/targets/queue?id=bar", queue(listOf("a", "b")))
        val held = listed()
        call("POST", "/targets/queue?id=bar", adding("c"))
        val stale = control(TargetControl(TargetAction.EDIT, edit = QueueEdit.PlayInstead("b"), playingId = "b"))

        val (code, text) = call("POST", "/targets/control?id=bar&${naming(held)}", stale)

        assertEquals(409, code)
        assertEquals(setOf("error"), TargetsJson.parseToJsonElement(text).jsonObject.keys)
        assertEquals(1, listed("?${naming(held)}").change?.rowsSent)
    }

    @Test
    fun `one row added to a list of 6000 is a small answer`() {
        call("POST", "/targets/queue?id=bar", queue((1..6_000).map { "item-$it" }))
        val held = listed()

        val whole = call("POST", "/targets/queue?id=bar", adding("one")).second.length
        val change = call("POST", "/targets/queue?id=bar&${naming(held)}", adding("two")).second.length

        println("dewidebug one row added to 6000: whole=$whole changed=$change characters")
        assertTrue("$change of $whole", change < 5_000 && whole > 1_000_000)
    }
}
