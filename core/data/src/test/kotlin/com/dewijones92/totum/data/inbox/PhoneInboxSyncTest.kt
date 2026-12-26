package com.dewijones92.totum.data.inbox

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomePiCall
import com.dewijones92.totum.data.home.PiReach
import com.dewijones92.totum.data.targets.Requester
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PhoneInboxSyncTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val me = Requester("phone-b", "Pixel 7 (bbbb)")
    private val announced = mutableListOf<Pair<Int, List<String>>>()
    private val acked = mutableListOf<List<String>>()
    private var answer: HomeAnswer<InboxAnswer> = HomeAnswer.Ok(InboxAnswer())
    private var ackAnswer: HomeAnswer<Unit> = HomeAnswer.Ok(Unit)
    private var clock = 1_000L

    private val api = object : PhoneInboxApi {
        override suspend fun poll(me: Requester) = answer

        override suspend fun send(send: InboxSend): HomeAnswer<Unit> = HomeAnswer.Ok(Unit)

        override suspend fun ack(me: Requester, ids: List<String>): HomeAnswer<Unit> {
            acked += ids
            return ackAnswer
        }
    }

    private fun item(id: String) = BackupItem(id, "src", "Item $id", contentKind = "STANDARD", playbackType = "VIDEO")

    private fun message(sendId: String, vararg ids: String) =
        InboxMessage(sendId, "phone-a", "Pixel 4a (aaaa)", 5, ids.map(::item))

    private fun received(store: NewFromPhonesStore = InMemoryNewFromPhones()) = NewFromPhones(store) { clock }

    private fun sync(received: NewFromPhones, reachable: Boolean = true) = PhoneInboxSync(
        api = { api.takeIf { reachable } },
        me = { me },
        received = received,
        announce = { n, from -> announced += n to from },
    )

    private fun poll(sync: PhoneInboxSync) = runBlocking { sync.poll("a test") }

    @Test
    fun `a poll files each sent item under New, tells the Pi they arrived and announces once`() {
        val inbox = received()
        answer = HomeAnswer.Ok(InboxAnswer(listOf(message("s1", "v1", "v2"), message("s2", "v3"))))

        val polled = poll(sync(inbox))

        assertEquals(3, polled.newItems)
        assertEquals(listOf("v1", "v2", "v3"), inbox.entries.value.map { it.item.itemId })
        assertEquals(listOf("s1", "s2"), acked.single())
        assertEquals(listOf(3 to listOf("Pixel 4a (aaaa)")), announced)
    }

    @Test
    fun `an item sent twice in one go is one row, also when an older build wrote it down twice`() {
        val inbox = received()
        answer = HomeAnswer.Ok(InboxAnswer(listOf(message("s1", "v1", "v2", "v1"))))

        assertEquals(2, poll(sync(inbox)).newItems)
        assertEquals(listOf("s1|v1", "s1|v2"), inbox.entries.value.map { it.key })

        val written = inbox.entries.value
        val again = received(InMemoryNewFromPhones(written + written))
        assertEquals(written, again.entries.value)
    }

    @Test
    fun `a message handed over twice is filed once and does not announce again`() {
        val inbox = received()
        answer = HomeAnswer.Ok(InboxAnswer(listOf(message("s1", "v1"))))
        val sync = sync(inbox)

        poll(sync)
        val second = poll(sync)

        assertEquals(0, second.newItems)
        assertEquals(1, inbox.entries.value.size)
        assertEquals(1, announced.size)
    }

    @Test
    fun `a failed ack still files the items, and the next poll does not duplicate them`() {
        val inbox = received()
        answer = HomeAnswer.Ok(InboxAnswer(listOf(message("s1", "v1"))))
        ackAnswer = HomeAnswer.No("❌ no", unreachable = true)

        assertEquals(1, poll(sync(inbox)).newItems)
        assertEquals(0, poll(sync(inbox)).newItems)
        assertEquals(1, inbox.entries.value.size)
    }

    @Test
    fun `other phones are listed without this one`() {
        answer = HomeAnswer.Ok(
            InboxAnswer(phones = listOf(InboxPhone("phone-a", "Pixel 4a (aaaa)", 3), InboxPhone(me.id, me.label, 4))),
        )
        val sync = sync(received())

        poll(sync)

        assertEquals(listOf("phone-a"), sync.phones.value.map { it.id })
    }

    @Test
    fun `an unreachable Pi or no home server is reported as not reached and files nothing`() {
        val inbox = received()
        answer = HomeAnswer.No("❌ The home server didn't answer", unreachable = true)
        assertFalse(poll(sync(inbox)).reached)
        assertFalse(poll(sync(inbox, reachable = false)).reached)
        assertTrue(inbox.entries.value.isEmpty())
    }

    @Test
    fun `a Pi that does not know the inbox route is said to need updating, not to have not answered`() {
        val inbox = received()
        answer = HomeAnswer.No(HomePiCall.NEEDS_UPDATING, 404, piTooOld = true)
        val sync = sync(inbox)

        val polled = poll(sync)

        assertEquals(PiReach.TOO_OLD, polled.reach)
        assertFalse(polled.reached)
        assertTrue(polled.note, "needs updating" in polled.note)
        assertFalse(polled.note, "did not answer" in polled.note)
        assertEquals(PiReach.TOO_OLD, sync.reach.value)
        assertTrue(inbox.entries.value.isEmpty())
    }

    @Test
    fun `a Pi that does not answer, and no home server at all, each keep their own state`() {
        answer = HomeAnswer.No("❌ The home server didn't answer", unreachable = true)
        val sync = sync(received())
        assertEquals(PiReach.NO_ANSWER, poll(sync).reach)
        assertEquals(PiReach.NO_ANSWER, sync.reach.value)

        assertEquals(PiReach.NOT_SET_UP, poll(sync(received(), reachable = false)).reach)
        assertEquals(
            PiReach.REACHED,
            run {
                answer = HomeAnswer.Ok(InboxAnswer())
                poll(sync).reach
            }
        )
        assertEquals(PiReach.REACHED, sync.reach.value)
    }

    @Test
    fun `dismissing one or all is remembered across a restart`() {
        val file = File(tmp.root, "new.json")
        val inbox = received(FileNewFromPhones(file))
        answer = HomeAnswer.Ok(InboxAnswer(listOf(message("s1", "v1", "v2", "v3"))))
        poll(sync(inbox))

        inbox.dismiss("s1|v2", "a test")
        assertEquals(listOf("v1", "v3"), received(FileNewFromPhones(file)).entries.value.map { it.item.itemId })

        inbox.dismissAll("a test")
        assertTrue(received(FileNewFromPhones(file)).entries.value.isEmpty())
    }

    @Test
    fun `a dismissed item that the Pi hands over again comes back, so a dismissal is not a block`() {
        val inbox = received()
        answer = HomeAnswer.Ok(InboxAnswer(listOf(message("s1", "v1"))))
        poll(sync(inbox))
        inbox.dismiss("s1|v1", "a test")

        assertEquals(1, poll(sync(inbox)).newItems)
    }

    @Test
    fun `the held list is capped, oldest first`() {
        val inbox = received()
        val many = (0 until PhoneInboxRules.MAX_NEW_KEPT + 5).map { "v$it" }.toTypedArray()
        inbox.add(message("big", *many))

        assertEquals(PhoneInboxRules.MAX_NEW_KEPT, inbox.entries.value.size)
        assertEquals("v5", inbox.entries.value.first().item.itemId)
    }

    @Test
    fun `an unreadable file starts empty rather than crashing`() {
        val file = File(tmp.root, "new.json")
        file.writeText("{ not json")

        assertTrue(received(FileNewFromPhones(file)).entries.value.isEmpty())
    }

    @Test
    fun `a send is capped at the item limit`() {
        val items = (0..PhoneInboxRules.MAX_ITEMS_PER_SEND + 10).map { item("v$it") }

        val send = PhoneInboxRules.send(me, InboxPhone("phone-a", "x", 0), items, "s1", 9)

        assertEquals(PhoneInboxRules.MAX_ITEMS_PER_SEND, send.items.size)
        assertEquals("phone-b", send.fromId)
    }
}
