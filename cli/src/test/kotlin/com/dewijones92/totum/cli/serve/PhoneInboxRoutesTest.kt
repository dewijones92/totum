package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.inbox.InboxPhone
import com.dewijones92.totum.data.inbox.PhoneInboxClient
import com.dewijones92.totum.data.inbox.PhoneInboxRules
import com.dewijones92.totum.data.targets.Requester
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress

class PhoneInboxRoutesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private var now = DAY_ONE
    private val pixel4 = Requester("phone-a", "Pixel 4a (aaaa)")
    private val pixel7 = Requester("phone-b", "Pixel 7 (bbbb)")
    private val servers = mutableListOf<HttpServer>()

    @After
    fun stop() = servers.forEach { it.stop(0) }

    private fun store() = PhoneInboxStore(java.io.File(folder.root, "inbox.json")) { now }

    private fun clientFor(store: PhoneInboxStore): PhoneInboxClient {
        val routes = PhoneInboxRoutes(store)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                routes.handle(exchange, exchange.requestMethod, exchange.requestURI.path)
                exchange.close()
            }
            start()
        }.also { servers += it }
        return PhoneInboxClient(OkHttpClient(), "http://127.0.0.1:${server.address.port}", { "token" })
    }

    private fun item(id: String) = BackupItem(
        itemId = id,
        sourceId = "yt:chan",
        title = "Item $id",
        contentKind = "STANDARD",
        playbackType = "VIDEO",
        handle = "https://www.youtube.com/watch?v=$id",
        durationMs = MINUTE,
    )

    private fun send(
        client: PhoneInboxClient,
        sendId: String,
        vararg ids: String,
        to: String = pixel7.id,
        from: Requester = pixel4,
    ) =
        runBlocking {
            client.send(
                PhoneInboxRules.send(from, InboxPhone(to, "x", 0), ids.map(::item), sendId, now),
            )
        }

    private fun poll(client: PhoneInboxClient, me: Requester) = (runBlocking { client.poll(me) } as HomeAnswer.Ok).value

    @Test
    fun `a phone that has polled is offered to the others, and a send lands in its inbox once`() {
        val client = clientFor(store())
        poll(client, pixel7)
        val seenByA = poll(client, pixel4)
        assertEquals(listOf(pixel7.id), seenByA.phones.filter { it.id != pixel4.id }.map { it.id })

        assertTrue(send(client, "s1", "v1", "v2") is HomeAnswer.Ok)
        val got = poll(client, pixel7)
        assertEquals(1, got.messages.size)
        assertEquals("s1", got.messages.single().sendId)
        assertEquals(listOf("v1", "v2"), got.messages.single().items.map { it.itemId })
        assertEquals(pixel4.label, got.messages.single().fromLabel)
        assertEquals(0, poll(client, pixel4).messages.size)
    }

    @Test
    fun `a message stays until the phone acks it, so a poll that dies on the way home loses nothing`() {
        val client = clientFor(store())
        poll(client, pixel7)
        send(client, "s1", "v1")
        assertEquals(1, poll(client, pixel7).messages.size)
        assertEquals(1, poll(client, pixel7).messages.size)
        runBlocking { client.ack(pixel7, listOf("s1")) }
        assertEquals(0, poll(client, pixel7).messages.size)
    }

    @Test
    fun `a resend of the same send id is held once`() {
        val client = clientFor(store())
        poll(client, pixel7)
        send(client, "s1", "v1")
        send(client, "s1", "v1")
        assertEquals(1, poll(client, pixel7).messages.size)
    }

    @Test
    fun `a send to a phone the Pi has never heard from is refused with the reason`() {
        val client = clientFor(store())
        val answer = send(client, "s1", "v1", to = "ghost")
        assertTrue(answer is HomeAnswer.No)
        assertEquals(false, (answer as HomeAnswer.No).unreachable)
        assertTrue(answer.reason, answer.reason.contains("never signed in"))
    }

    @Test
    fun `a phone cannot send to itself and an empty send is refused`() {
        val client = clientFor(store())
        poll(client, pixel4)
        assertTrue(send(client, "s1", "v1", to = pixel4.id) is HomeAnswer.No)
        assertTrue(send(client, "s2", to = pixel4.id) is HomeAnswer.No)
    }

    @Test
    fun `messages older than thirty days are dropped and the oldest go first past the cap`() {
        val store = store()
        val client = clientFor(store)
        poll(client, pixel7)
        send(client, "old", "v1")
        now += PhoneInboxRules.KEEP_MS + 1
        assertEquals(0, poll(client, pixel7).messages.size)

        repeat(PhoneInboxRules.MAX_MESSAGES_PER_PHONE + 3) { send(client, "m$it", "v$it") }
        val kept = poll(client, pixel7).messages
        assertEquals(PhoneInboxRules.MAX_MESSAGES_PER_PHONE, kept.size)
        assertEquals("m3", kept.first().sendId)
    }

    @Test
    fun `the inbox survives the Pi restarting`() {
        poll(clientFor(store()), pixel7)
        send(clientFor(store()), "s1", "v1")
        assertEquals(1, poll(clientFor(store()), pixel7).messages.size)
    }

    private companion object {
        const val DAY_ONE = 1_800_000_000_000L
        const val MINUTE = 60_000L
    }
}
