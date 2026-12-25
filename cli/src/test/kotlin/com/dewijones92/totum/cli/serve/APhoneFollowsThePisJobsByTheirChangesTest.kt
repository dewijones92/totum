package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.common.BotBackOff
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.data.ask.AskAnswer
import com.dewijones92.totum.data.ask.AskJson
import com.dewijones92.totum.data.ask.AskRequest
import com.dewijones92.totum.data.ask.VetAnswer
import com.dewijones92.totum.data.ask.VetRequest
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobList
import com.dewijones92.totum.data.home.HomeJobs
import com.dewijones92.totum.data.home.HomeJobsApi
import com.dewijones92.totum.data.home.HomeJobsClient
import com.dewijones92.totum.polite.Politeness
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

class APhoneFollowsThePisJobsByTheirChangesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val scope = OwnedScope()
    private val noInternet = Interceptor { throw IOException("this test fetches nothing: ${it.request().url}") }
    private val noBrain = object : Brain {
        override suspend fun suggest(request: AskRequest) = AskAnswer(emptyList())
        override suspend fun vet(request: VetRequest) = VetAnswer(emptyList())
    }
    private val home by lazy {
        HomeDownloads(
            dataDir = tmp.newFolder("data"),
            downloadDir = tmp.newFolder("downloads"),
            scope = scope,
            freeFloorBytes = 0,
            polite = Politeness(PoliteGate(maxInFlight = 4, perSecond = 1_000.0, burst = 1_000), BotBackOff()),
            transport = noInternet,
        )
    }
    private val server = lazy { AskServer(noBrain, scope, HomeRoutes(home)).start(0) }
    private val base by lazy { "http://localhost:${server.value.address.port}" }
    private val client by lazy { HomeJobsClient(OkHttpClient(), base, { "a-device-token" }) }

    @After
    fun stop() {
        if (server.isInitialized()) server.value.stop(0)
        scope.shutDown()
    }

    private fun send(id: String) = runBlocking {
        val item = BackupItem(id, "feed", "Episode $id", contentKind = "STANDARD", playbackType = "PODCAST")
        val file = tmp.newFile().apply { writeBytes(ByteArray(2_000) { it.toByte() }) }
        assertEquals(HomeAnswer.Ok(Unit), client.upload(item, audioOnly = true, file) { _, _ -> })
    }

    private class Phone(api: HomeJobsApi) {
        private val list = HomeJobList(api)
        var jobs: Map<String, HomeJob> = emptyMap()
            private set
        val holds: Set<String> get() = jobs.keys

        fun ask() = runBlocking {
            val answer = list.read { heard -> jobs = heard.jobs.associateBy { it.id } }
            assertTrue("$answer", answer is HomeAnswer.Ok)
        }
    }

    private fun raw(query: String = ""): String = HttpClient.newHttpClient().send(
        HttpRequest.newBuilder(URI("$base/jobs$query")).GET().build(),
        HttpResponse.BodyHandlers.ofString(),
    ).body()

    @Test
    fun `a phone that asks again is sent only what changed, and still holds the whole list`() {
        val ids = (1..20).map { "https://feed.example/ep/$it" }
        ids.forEach(::send)
        val phone = Phone(client)
        phone.ask()
        assertEquals(ids.toSet(), phone.holds)

        val number = runBlocking { (client.jobs("") as HomeAnswer.Ok).value.listNumber }
        val quiet = raw("?since=$number")
        assertTrue("nothing changed, yet it sent ${quiet.length} characters", quiet.length < raw().length / 10)

        send("https://feed.example/ep/21")
        runBlocking { client.cancel(ids.first()) }
        phone.ask()

        assertEquals(ids.drop(1).toSet() + "https://feed.example/ep/21", phone.holds)
        assertEquals("in the Pi's own order", runBlocking { home.jobs() }.jobs, phone.jobs.values.toList())
        assertTrue(client.listCounts(), "with the whole list and 1 with only what changed" in client.listCounts())
    }

    @Test
    fun `a file that vanishes from the Pi is a change every phone hears of`() {
        send("https://feed.example/ep/1")
        send("https://feed.example/ep/2")
        val phone = Phone(client)
        phone.ask()
        val before = phone.jobs

        runBlocking { checkNotNull(home.fileOf("https://feed.example/ep/1")).delete() }
        phone.ask()

        assertEquals(runBlocking { home.jobs() }.jobs, phone.jobs.values.toList())
        assertNotEquals(before, phone.jobs)
    }

    @Test
    fun `an app from before the numbers still gets the whole list, and can read it`() {
        send("https://feed.example/ep/1")
        val phone = Phone(client)
        phone.ask()

        repeat(2) {
            val answer = raw()
            val fields = AskJson.parseToJsonElement(answer).jsonObject
            assertEquals(1, fields.getValue("jobs").jsonArray.size)
            assertNull("an old app would take changes for the whole list", fields["changesSince"])
            assertEquals(1, AskJson.decodeFromString(OldHomeJobs.serializer(), answer).jobs.size)
            assertEquals(1, AskJson.decodeFromString(OldHomeJobs.serializer(), raw("?since=")).jobs.size)
        }
    }

    @Test
    fun `a new app reads a Pi from before the numbers whole every time`() {
        send("https://feed.example/ep/1")
        val oldPi = object : HomeJobsApi by client {
            override suspend fun jobs(since: String?): HomeAnswer<HomeJobs> {
                val old = AskJson.decodeFromString(OldHomeJobs.serializer(), raw())
                return HomeAnswer.Ok(HomeJobs(old.jobs, old.freeBytes, old.youTubeSignedIn))
            }
        }
        val phone = Phone(oldPi)
        phone.ask()
        send("https://feed.example/ep/2")
        phone.ask()
        runBlocking { client.cancel("https://feed.example/ep/1") }
        phone.ask()

        assertEquals(setOf("https://feed.example/ep/2"), phone.holds)
    }

    @Serializable
    private data class OldHomeJobs(val jobs: List<HomeJob>, val freeBytes: Long, val youTubeSignedIn: Boolean)
}
