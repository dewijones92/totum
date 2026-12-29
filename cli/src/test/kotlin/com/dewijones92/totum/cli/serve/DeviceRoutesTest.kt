package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.data.home.DeviceBookClient
import com.dewijones92.totum.data.home.DeviceFacts
import com.dewijones92.totum.data.home.DeviceTold
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.KnownDevice
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

/** The app's own client against the routes that `totum serve` answers it with. */
class DeviceRoutesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private var now = 1_000L
    private val servers = mutableListOf<HttpServer>()
    private val file get() = File(folder.root, "devices/known.json")

    @Before
    fun quiet() = Breadcrumbs.clear()

    @After
    fun stop() = servers.forEach { it.stop(0) }

    private fun started(): String {
        val routes = DeviceRoutes(DeviceBookFile(file) { now })
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                routes.handle(exchange, exchange.requestMethod, exchange.requestURI.path)
                exchange.close()
            }
            start()
        }.also { servers += it }
        return "http://127.0.0.1:${server.address.port}"
    }

    private fun clientOf(base: String) = DeviceBookClient(OkHttpClient(), { base }) { "token" }

    private fun DeviceBookClient.known(vararg ids: String): List<KnownDevice> =
        (runBlocking { about(ids.toList()) } as HomeAnswer.Ok).value

    private val facts =
        DeviceFacts(DeviceFacts.TABLET, "Acme Tab 5", homeAddress = "192.0.2.7", country = "QQ", playsOn = "Den TV")

    @Test
    fun `facts come back with their age, also after a restart`() = runBlocking<Unit> {
        val client = clientOf(started())
        assertTrue(client.tell(DeviceTold("a1", "own-a", facts)) is HomeAnswer.Ok)

        val known = KnownDevice("a1", "own-a", facts, toldAtMs = 1_000)
        assertEquals(listOf(known), client.known("a1", "b2"))
        assertEquals(listOf(known), clientOf(started()).known("a1", "b2"))
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
    }

    @Test
    fun `a sign-out takes the facts out of the file`() = runBlocking<Unit> {
        val client = clientOf(started())
        client.tell(DeviceTold("a1", "own-a", facts))

        client.forget("a1")

        assertEquals(emptyList<KnownDevice>(), client.known("a1"))
        listOf("192.0.2.7", "Den TV").forEach { assertFalse(it, it in file.readText()) }
    }

    @Test
    fun `only those asked about are answered, and the others go after a day`() {
        val client = clientOf(started())
        runBlocking {
            client.tell(DeviceTold("a1", "own-a", facts))
            client.tell(DeviceTold("b2", "own-b", facts))
        }

        assertEquals(listOf("a1"), client.known("a1").map { it.signIn })
        assertTrue("own-b" in file.readText())
        now += 86_400_000L
        client.known("a1")
        assertFalse("own-b" in file.readText())
    }

    @Test
    fun `nothing that a device told is logged, only how many are known`() {
        val client = clientOf(started())
        runBlocking { client.tell(DeviceTold("a1", "own-a", facts)) }
        client.known("a1")

        val logged = Breadcrumbs.snapshot().joinToString("\n") { it.message }
        assertTrue(logged, "1 device(s) known" in logged)
        listOf("192.0.2.7", "QQ", "Den TV", "Acme").forEach { assertFalse(it, it in logged) }
    }

    @Test
    fun `a file that cannot be read is kept aside and begun anew`() {
        file.parentFile.mkdirs()
        file.writeText("not json")

        assertEquals(emptyList<KnownDevice>(), clientOf(started()).known("a1"))
        val aside = file.parentFile.listFiles().orEmpty().filter { it.name != file.name }
        assertEquals(listOf("not json"), aside.map { it.readText() })
    }

    @Test
    fun `a body that makes no sense is refused and changes nothing`() {
        val base = started()
        val body = "{\"signIn\":[]}".toRequestBody("application/json".toMediaType())

        val code = OkHttpClient().newCall(Request.Builder().url("$base/devices/tell").post(body).build()).execute()
            .use { it.code }

        assertEquals(400, code)
        assertFalse(file.exists())
    }
}
