package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomeAnswer.No
import com.dewijones92.totum.data.home.InMemoryOutbox
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.data.home.QueuedPhoneSend
import com.dewijones92.totum.data.inbox.InMemoryNewFromPhones
import com.dewijones92.totum.data.inbox.InboxAnswer
import com.dewijones92.totum.data.inbox.InboxPhone
import com.dewijones92.totum.data.inbox.InboxSend
import com.dewijones92.totum.data.inbox.NewFromPhones
import com.dewijones92.totum.data.inbox.PhoneInboxApi
import com.dewijones92.totum.data.inbox.PhoneInboxRules
import com.dewijones92.totum.data.inbox.PhoneInboxSync
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.inbox.PhoneInboxHub
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SendToPhoneOutboxTest {

    private val store = InMemoryOutbox()
    private var online = true
    private val said = mutableListOf<String>()
    private val tokens = OAuthTokens(AccessToken("a"), RefreshToken("r"), 9)
    private val me = Requester("phone-a", "Pixel 4a (aaaa)")
    private val target = InboxPhone("phone-b", "Pixel 7 (bbbb)", 1)

    private var answer: HomeAnswer<Unit> = HomeAnswer.Ok(Unit)
    private val sent = mutableListOf<InboxSend>()

    private val inbox = object : PhoneInboxApi {
        override suspend fun poll(me: Requester): HomeAnswer<InboxAnswer> = HomeAnswer.Ok(InboxAnswer())

        override suspend fun send(send: InboxSend): HomeAnswer<Unit> {
            sent += send
            return answer
        }

        override suspend fun ack(me: Requester, ids: List<String>): HomeAnswer<Unit> = HomeAnswer.Ok(Unit)
    }

    private val notices = object : HomeNotices {
        override fun started(title: String) { said += "started $title" }
        override fun ready(title: String) { said += "ready $title" }
        override fun refused(title: String, why: String) { said += "refused $title: $why" }
        override fun problem(key: String, text: String) { said += "problem $text" }
        override fun waiting(title: String, online: Boolean) { said += "waiting $title online=$online" }
    }

    private fun home(scope: CoroutineScope, wired: Boolean = true) = HomeDownloads(
        FakeHomeApi(),
        PhoneSide({ tokens }, { listOf(PhoneDecoder("avc", 1080, true)) }, { false }, online = { online }),
        FakeDownloadManager(),
        Operations(),
        notices,
        scope,
        Pacing(pollMs = 1),
        HomeMemory(clock = { NOW }, outbox = store),
    ).also { if (wired) it.phoneInbox = inbox }

    private fun message(vararg ids: String) = PhoneInboxRules.send(
        me,
        target,
        ids.map { BackupItem(it, "src", "Item $it", contentKind = "STANDARD", playbackType = "VIDEO") },
        "send-1",
        NOW,
    )

    @Test
    fun `a send the Pi takes is accepted and holds nothing`() = runTest {
        val home = home(backgroundScope)

        val started = home.sendToPhone(message("v1", "v2"), "A list", target.label)

        assertEquals(Started.Accepted("send-1"), started)
        assertEquals(1, sent.size)
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun `a send made while home is away is held, persisted and says it is waiting`() = runTest {
        val home = home(backgroundScope)
        answer = No("❌ The home server didn't answer", unreachable = true)

        val started = home.sendToPhone(message("v1"), "A film", target.label)

        assertEquals(Started.Held(becauseOffline = false), started)
        assertEquals(listOf("send:send-1"), store.load().map { it.key })
        assertEquals(
            "the held entry names who it is for",
            target.label,
            (store.load().single() as QueuedPhoneSend).toLabel
        )
        assertEquals(listOf("waiting A film online=true"), said)
    }

    @Test
    fun `a held send goes when home answers again, with the same send id, and the entry is gone`() = runTest {
        val home = home(backgroundScope)
        answer = No("❌ The home server didn't answer", unreachable = true)
        home.sendToPhone(message("v1"), "A film", target.label)

        answer = HomeAnswer.Ok(Unit)
        home.refresh("back")

        assertEquals(listOf("send-1", "send-1"), sent.map { it.sendId })
        assertTrue(store.load().isEmpty())
        home.refresh("again")
        assertEquals("a delivered entry is never sent twice", 2, sent.size)
    }

    @Test
    fun `a send the Pi refuses is not held, and says why`() = runTest {
        val home = home(backgroundScope)
        answer = No("❌ that phone has never signed in to this Pi", 400)

        val started = home.sendToPhone(message("v1"), "A film", target.label)

        assertEquals(Started.Refused("❌ that phone has never signed in to this Pi"), started)
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun `a held send the Pi later refuses is dropped with a notice, not retried forever`() = runTest {
        val home = home(backgroundScope)
        answer = No("❌ The home server didn't answer", unreachable = true)
        home.sendToPhone(message("v1"), "A film", target.label)

        answer = No("❌ that phone has never signed in to this Pi", 400)
        home.refresh("back")

        assertTrue(store.load().isEmpty())
        assertTrue(said.last(), said.last().startsWith("refused A film"))
    }

    private suspend fun noteOfSending(count: Int, home: HomeDownloads): String? {
        val hub = PhoneInboxHub(
            NewFromPhones(InMemoryNewFromPhones()),
            PhoneInboxSync({ inbox }, { me }, NewFromPhones(InMemoryNewFromPhones())),
            { home },
            { me },
            Operations(),
            clock = { NOW },
            newId = { "send-1" },
        )
        val items = (1..count).map {
            MediaItem(MediaItemId("v$it"), SourceId("src"), "Item $it", publishedAt = null, duration = null)
                .asPlayable()
        }
        val words = PhoneInboxHub.SendWords(
            done = { "sent to $it" },
            held = { "held for $it" },
            refused = { who, why -> "refused by $who: $why" },
            onlyFirst = { going, asked -> "only $going of $asked" },
        )
        return (hub.send(PhoneInboxHub.Ask("A list", items), target, { it }, words) as OperationEnd.Done).note
    }

    @Test
    fun `a list longer than one send says that only its first hundred went`() = runTest {
        val note = noteOfSending(250, home(backgroundScope))

        assertEquals((1..100).map { "v$it" }, sent.single().items.map { it.itemId })
        assertEquals("sent to Pixel 7 (bbbb) only 100 of 250", note)
    }

    @Test
    fun `a long list held for later says the same, and a list of a hundred says nothing of it`() = runTest {
        val home = home(backgroundScope)
        assertEquals("sent to Pixel 7 (bbbb)", noteOfSending(100, home))

        answer = No("❌ The home server didn't answer", unreachable = true)

        assertEquals("held for Pixel 7 (bbbb) only 100 of 101", noteOfSending(101, home))
    }

    @Test
    fun `with no home server wired a send says so and holds nothing`() = runTest {
        val home = home(backgroundScope, wired = false)

        assertEquals(Started.NoHomeServer, home.sendToPhone(message("v1"), "A film", target.label))
        assertTrue(store.load().isEmpty())
    }

    private companion object {
        const val NOW = 5_000L
    }
}
