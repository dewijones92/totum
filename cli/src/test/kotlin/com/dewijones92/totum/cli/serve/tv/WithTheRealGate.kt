package com.dewijones92.totum.cli.serve.tv

import com.dewijones92.totum.cli.serve.AskServer
import com.dewijones92.totum.cli.serve.Brain
import com.dewijones92.totum.cli.serve.cast.CastFixtures
import com.dewijones92.totum.cli.serve.cast.FakeOrigin
import com.dewijones92.totum.cli.serve.cast.PiStreams
import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.targets.TargetDecks
import com.dewijones92.totum.cli.serve.targets.TargetSounds
import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.cli.testsupport.RealGate
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.data.ask.AskAnswer
import com.dewijones92.totum.data.ask.AskRequest
import com.dewijones92.totum.data.ask.VetAnswer
import com.dewijones92.totum.data.ask.VetRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.playback.cast.LocalManifests
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** The real `totum-auth` with a phone signed in, the server as it runs on the Pi behind it, and sound to play. */
internal abstract class WithTheRealGate {

    @get:Rule
    val tmp = TemporaryFolder()

    @Volatile internal var ahead = 0L
    internal val clock = { System.currentTimeMillis() + ahead }
    internal val phone = "e".repeat(64)
    internal val scope = OwnedScope()
    internal val fixtures = CastFixtures()
    internal val tones = listOf("one", "two").associateWith { fixtures.tone("$it.wav", 3) }
    internal val film by lazy { fixtures.film("reel.mp4", "libx264") }
    internal val castPort = TestPorts.free()
    internal val streams = PiStreams(ProcessedSound(weights = { null }), "http://pi:$castPort", castPort)
    internal val tvs by lazy { FarTvs(File(tmp.root, "far-tvs.json"), clock, pollWaitMs = 500) }
    internal val queues by lazy { tmp.newFolder() }
    internal val gateKeeps by lazy { tmp.newFolder() }
    internal var lookEveryMs = 300L
    internal val site = FakeOrigin(emptyMap())
    internal val live by lazy {
        val pieces = "http://127.0.0.1:${site.port}/live-0?host=googlevideo.com&amp;sq=${'$'}Number${'$'}"
        LocalManifests.publish(
            "far-live",
            """<MPD type="dynamic"><Period><AdaptationSet><Representation id="1"><SegmentTemplate media="$pieces"/>""" +
                "</Representation></AdaptationSet></Period></MPD>",
        ).value
    }
    internal val decks by lazy {
        val sounds = TargetSounds { item, _ ->
            when (val id = item.item.id.value) {
                "live" -> live
                "film" -> film.path
                "list", "list-at-the-end" -> "http://127.0.0.1:${site.port}/$id.m3u8"
                else -> tones[id]?.path
            }
        }
        TargetDecks(queues, scope, sounds, listOf(FarTvSource(tvs, streams)), clock = clock)
    }
    internal val gate: RealGate by lazy { RealGate(gateKeeps, phone, cutsOff = "/fetch") { pi.address.port } }
    internal val door = TvDoor()
    internal val pi by lazy {
        val standing = TotumAuthStanding(gate.auths)
        val routes = scope.farTvRoutes(tvs, decks, streams, standing, door, lookEveryMs)
        AskServer(NoBrain, scope, more = listOf(routes)).start(0)
    }
    internal val http = HttpClient.newHttpClient()

    @After
    fun tidy() {
        gate.stop()
        pi.stop(0)
        site.close()
        scope.shutDown()
    }

    internal class Got(val status: Int, val body: ByteArray) {
        val text: String get() = body.toString(Charsets.UTF_8)
    }

    internal fun call(path: String, token: String?, said: String? = null, port: Int = gate.port): Got {
        val ask = HttpRequest.newBuilder(URI("http://localhost:$port$path"))
        token?.let { ask.header(HomeServerAuth.HEADER, it) }
        said?.let { ask.POST(HttpRequest.BodyPublishers.ofString(it)) }
        val answer = http.send(ask.build(), HttpResponse.BodyHandlers.ofByteArray())
        return Got(answer.statusCode(), answer.body())
    }

    internal fun letIn(id: String): String {
        val answer = call("/auth/tv", phone, "id=$id&name=Attic")
        assertEquals(answer.text, 200, answer.status)
        return Json.parseToJsonElement(answer.text).jsonObject.getValue("token").jsonPrimitive.content
    }

    internal suspend fun deck() = checkNotNull(decks.deck(TV)) { "the TV is no target" }

    internal suspend fun eventually(what: String, isSo: (TargetState) -> Boolean): TargetState {
        repeat(TRIES * 2) {
            deck().state().takeIf(isSo)?.let { return it }
            Thread.sleep(TRY_AGAIN_MS)
        }
        error("never: $what; it is ${deck().state()}")
    }

    internal fun waitUntil(what: String, isSo: () -> Boolean) {
        repeat(TRIES * 2) {
            if (isSo()) return
            Thread.sleep(TRY_AGAIN_MS)
        }
        error("never: $what")
    }

    private object NoBrain : Brain {
        override suspend fun suggest(request: AskRequest) = AskAnswer(emptyList())
        override suspend fun vet(request: VetRequest) = VetAnswer(emptyList())
    }

    internal companion object {
        const val TV = "tv-0a1b2c3d-1111-4222-8333-444455556666"
        const val TRIES = 60
        const val TRY_AGAIN_MS = 100L
    }
}
