package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsJson
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TargetsClientTest {

    private val server = MockWebServer()
    private val item = BackupItem("abc", "src", "Bluey", contentKind = "STANDARD", playbackType = "AUDIO")

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun client(token: String = "device") =
        TargetsClient(OkHttpClient(), server.url("/fetch").toString().trimEnd('/'), { token })

    private val state = """{"target":{"id":"lg-tv","label":"LG TV","kind":"TV"},"playing":true,"volume":40}"""

    @Test
    fun `the list is a GET with the token and each target is read with its kind`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"targets":[$state,{"target":{"id":"bar","label":"Soundbar"}}]}""",
            ).build(),
        )

        val answer = client().targets() as HomeAnswer.Ok

        val sent = server.takeRequest()
        assertEquals("GET", sent.method)
        assertEquals("/fetch/targets", sent.url.encodedPath)
        assertEquals("device", sent.headers[HomeServerAuth.HEADER])
        assertEquals(listOf("lg-tv", "bar"), answer.value.targets.map { it.target.id })
        assertEquals(listOf(TargetKind.TV, TargetKind.SPEAKER), answer.value.targets.map { it.target.kind })
        assertTrue(answer.value.targets[0].playing)
    }

    @Test
    fun `a read names the revision of each deck the phone holds, one value each, and a deck with none is not named`() =
        runTest {
            server.enqueue(MockResponse.Builder().code(200).body("""{"targets":[$state]}""").build())
            val held = listOf(
                TargetState(Target("lg-tv", "LG TV", TargetKind.TV), revision = 41),
                TargetState(Target("bar", "Soundbar"), revision = 0),
            )

            client().targets(held)

            val asked = server.takeRequest().url
            assertEquals("/fetch/targets", asked.encodedPath)
            assertEquals(listOf("41@lg-tv"), asked.queryParameterValues("have"))
        }

    @Test
    fun `a read with nothing held has no query at all, the shape every older Pi already answers`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body("""{"targets":[$state]}""").build())

        client().targets(emptyList())

        assertEquals(null, server.takeRequest().url.query)
    }

    @Test
    fun `a deck answered as unchanged reads back with its revision and no entries`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"targets":[{"target":{"id":"lg-tv","label":"LG TV","kind":"TV"},"at":4,"positionMs":9000,""" +
                    """"revision":41,"entriesUnchanged":true}]}""",
            ).build(),
        )

        val deck = (client().targets(emptyList()) as HomeAnswer.Ok).value.targets.single()

        assertTrue(deck.entriesUnchanged)
        assertEquals(41L, deck.revision)
        assertEquals(4, deck.at)
        assertTrue(deck.entries.isEmpty())
    }

    @Test
    fun `a queue goes to the target's own path with its mode, items and who sent it`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(state).build())

        val answer = client().queue(
            "lg tv",
            TargetQueueRequest(
                listOf(item),
                QueueMode.PLAY,
                from = Requester("phone-1", "Dewi's Pixel"),
                startAtMs = 4_000,
                startItemId = "abc",
            ),
        )

        val sent = server.takeRequest()
        assertEquals("POST", sent.method)
        assertEquals("/fetch/targets/queue", sent.url.encodedPath)
        assertEquals("lg tv", sent.url.queryParameter("id"))
        assertEquals("application/json; charset=utf-8", sent.headers["Content-Type"])
        val body = TargetsJson.decodeFromString(TargetQueueRequest.serializer(), sent.body!!.utf8())
        assertEquals(QueueMode.PLAY, body.mode)
        assertEquals("phone-1", body.from?.id)
        assertEquals(4_000L, body.startAtMs)
        assertEquals("abc", body.startItemId)
        assertTrue((answer as HomeAnswer.Ok).value.playing)
    }

    @Test
    fun `a control goes to the control path and the new state comes back`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(state).build())

        val answer = client().control("lg-tv", TargetControl(TargetAction.VOLUME, volume = 40)) as HomeAnswer.Ok

        val sent = server.takeRequest()
        assertEquals("/fetch/targets/control", sent.url.encodedPath)
        assertEquals("lg-tv", sent.url.queryParameter("id"))
        val body = TargetsJson.decodeFromString(TargetControl.serializer(), sent.body!!.utf8())
        assertEquals(TargetAction.VOLUME, body.action)
        assertEquals(40, body.volume)
        assertEquals(40, answer.value.volume)
    }

    @Test
    fun `a refusal from the Pi keeps its words and its status`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(422).body("""{"error":"❌ Nothing in that was playable on LG TV"}""").build(),
        )
        server.enqueue(MockResponse.Builder().code(404).body("""{"error":"❌ No target sofa"}""").build())

        assertEquals(
            HomeAnswer.No("❌ Nothing in that was playable on LG TV", 422),
            client().queue("lg-tv", TargetQueueRequest(emptyList(), QueueMode.REPLACE)),
        )
        assertEquals(
            HomeAnswer.No("❌ No target sofa", 404),
            client().control("sofa", TargetControl(TargetAction.PAUSE)),
        )
    }

    @Test
    fun `the play log is a GET with the token and the cursor, and answers with its epoch and plays`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"epoch":"e1","latest":7,"plays":[{"seq":7,"targetId":"lg-tv","label":"📺 LG TV",""" +
                    """"item":{"itemId":"abc","sourceId":"src","title":"Bluey","contentKind":"STANDARD",""" +
                    """"playbackType":"AUDIO"},"atMs":1234}]}""",
            ).build(),
        )
        server.enqueue(MockResponse.Builder().code(200).body("""{"epoch":"e1","latest":7}""").build())

        val after = client().plays(6) as HomeAnswer.Ok
        val head = client().plays(null) as HomeAnswer.Ok

        val sent = server.takeRequest()
        assertEquals("GET", sent.method)
        assertEquals("/fetch/targets/plays", sent.url.encodedPath)
        assertEquals("6", sent.url.queryParameter("after"))
        assertEquals("device", sent.headers[HomeServerAuth.HEADER])
        assertEquals("e1", after.value.epoch)
        assertEquals(7L, after.value.latest)
        assertEquals(listOf(7L), after.value.plays.map { it.seq })
        assertEquals("📺 LG TV", after.value.plays.single().label)
        assertEquals(null, server.takeRequest().url.queryParameter("after"))
        assertEquals(emptyList<Long>(), head.value.plays.map { it.seq })
    }

    @Test
    fun `an older Pi with no play log answers 404 and the client says so`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(404).body("""{"error":"no such route: GET /targets/plays"}""").build()
        )

        val answer = client().plays(3) as HomeAnswer.No

        assertEquals(TargetsClient.NOT_FOUND, answer.httpCode)
    }

    @Test
    fun `with no token the play log is not asked for`() = runTest {
        assertEquals(HomeAnswer.No(HomePiCall.NOT_SIGNED_IN), client(token = " ").plays(1))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `with no token nothing is sent to any of the three`() = runTest {
        val signedOut = client(token = " ")

        assertEquals(HomeAnswer.No(HomePiCall.NOT_SIGNED_IN), signedOut.targets())
        assertEquals(
            HomeAnswer.No(HomePiCall.NOT_SIGNED_IN),
            signedOut.queue("x", TargetQueueRequest(emptyList(), QueueMode.END)),
        )
        assertEquals(HomeAnswer.No(HomePiCall.NOT_SIGNED_IN), signedOut.control("x", TargetControl(TargetAction.STOP)))
        assertEquals(0, server.requestCount)
    }

    private val holding = TargetState(
        Target("lg-tv", "LG TV", TargetKind.TV),
        entries = listOf(TargetEntry(item)),
        at = 0,
        revision = 41,
    )

    @Test
    fun `a control names the revision held, and an answer without entries is filled in from what is held`() = runTest {
        server.enqueue(
            MockResponse.Builder().code(200).body(
                """{"target":{"id":"lg-tv","label":"LG TV","kind":"TV"},"at":0,"volume":12,""" +
                    """"revision":41,"entriesUnchanged":true}""",
            ).build(),
        )

        val whole = WholeQueues(client())
        val answer = whole.control("lg-tv", TargetControl(TargetAction.PAUSE), holding) as HomeAnswer.Ok

        val asked = server.takeRequest().url
        assertEquals("lg-tv", asked.queryParameter("id"))
        assertEquals(listOf("41@lg-tv"), asked.queryParameterValues("have"))
        assertEquals(holding.entries, answer.value.entries)
        assertFalse(answer.value.entriesUnchanged)
        assertEquals(12, answer.value.volume)
    }

    @Test
    fun `a queue names the revision held, and an answer in full replaces what is held`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(state).build())

        val request = TargetQueueRequest(listOf(item), QueueMode.PLAY)
        val answer = client().queue("lg-tv", request, holding) as HomeAnswer.Ok

        assertEquals(listOf("41@lg-tv"), server.takeRequest().url.queryParameterValues("have"))
        assertTrue(answer.value.entries.isEmpty())
    }

    @Test
    fun `a list that came with a mark is named with it, on a read, a queue and a control`() = runTest {
        repeat(3) { server.enqueue(MockResponse.Builder().code(200).body(state).build()) }
        val marked = holding.copy(revisionMark = "9f3a11c2")

        client().queue("lg-tv", TargetQueueRequest(listOf(item), QueueMode.PLAY), marked)
        client().control("lg-tv", TargetControl(TargetAction.PAUSE), marked)
        client().targets(listOf(marked))

        repeat(3) {
            val asked = server.takeRequest().url
            assertEquals(listOf("41@lg-tv"), asked.queryParameterValues("have"))
            assertEquals(listOf("9f3a11c2@lg-tv"), asked.queryParameterValues("mark"))
        }
    }

    @Test
    fun `a control with nothing held names no revision, the shape every older Pi already answers`() = runTest {
        server.enqueue(MockResponse.Builder().code(200).body(state).build())

        client().control("lg-tv", TargetControl(TargetAction.PAUSE), held = null)

        assertEquals("id=lg-tv", server.takeRequest().url.query)
    }
}
