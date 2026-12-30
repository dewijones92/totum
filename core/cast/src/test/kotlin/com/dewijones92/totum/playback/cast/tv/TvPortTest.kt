package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class TvPortTest {
    private var now = 1_000_000L
    private val memory = FakeMemory().apply { keep(PairedPhone("a", "Phone a", "secret-a")) }
    private val invitations = mutableListOf<TvInvitation>()
    private val letIn = mutableListOf<Pair<String, HomeKey>>()
    private val port = TvPort(
        about = { TvAbout(TV_ID, "A test TV") },
        pairing = TvPairing({ TV_ID }, memory, { now }) {},
        memory = memory,
        clock = { now },
        today = { now },
        onLetIn = { phone, key -> letIn += phone.id to key },
        onInvited = invitations::add,
    )

    private fun ask(path: String, method: String = "GET", from: String = "192.0.2.7"): Pair<Int, String> {
        val reply = port.reply(HttpRequest(method, path, emptyMap(), from)) as HttpReply.Bytes
        return reply.status to String(reply.body)
    }

    private fun once() =
        TvWire.json.decodeFromString(TvOnce.serializer(), ask(TvWire.path(TvWire.ONCE, "phone" to "a")).second).once

    private fun come(once: String = once(), secret: String = "secret-a", phone: String = "a"): String {
        val path = TvWire.path(TvWire.COME, "phone" to phone, "port" to "8765", "once" to once)
        return path + TvWire.SIGNATURE + TvKeys.sign(secret, "GET $path")
    }

    private fun comesSaying(stay: String?): PairedPhone {
        val asked = listOf("phone" to "a", "port" to "8765", "once" to once())
        val said = asked + listOfNotNull(stay?.let { "stay" to it })
        val path = TvWire.path(TvWire.COME, said)
        assertEquals(200, ask(path + TvWire.SIGNATURE + TvKeys.sign("secret-a", "GET $path")).first)
        return memory.phones().single()
    }

    private fun refused(path: String, method: String = "GET", why: String) {
        val (status, body) = ask(path, method)
        assertEquals(403, status)
        assertTrue("$body should say $why", why in body)
        assertTrue(invitations.isEmpty())
    }

    @Test
    fun `a paired phone's call brings the TV to the address it called from`() {
        val once = once()

        assertEquals(200, ask(come(once)).first)

        assertEquals("http://192.0.2.7:8765", invitations.single().base)
        assertEquals(TvKeys.screenKey("secret-a", once), invitations.single().key)
    }

    @Test
    fun `an address in the call changes nothing`() {
        val path = TvWire.path(
            TvWire.COME,
            "phone" to "a",
            "port" to "8765",
            "once" to once(),
            "host" to "198.51.100.1",
        )

        ask(path + TvWire.SIGNATURE + TvKeys.sign("secret-a", "GET $path"))

        assertEquals("http://192.0.2.7:8765", invitations.single().base)
    }

    @Test
    fun `a call says whose TV it is, and one that says nothing changes nothing`() {
        assertEquals(null, comesSaying(null).visit)
        val began = now
        assertEquals(TvVisit(began), comesSaying("visit").visit)
        now += 60_000
        assertEquals("it does not begin again", TvVisit(began, usedMs = now), comesSaying("visit").visit)
        now += 60_000
        assertEquals(TvVisit(began, usedMs = now), comesSaying(null).visit)
        assertEquals(null, comesSaying("mine").visit)
        assertEquals("a word of later is a visit", TvVisit(now), comesSaying("forever").visit)
    }

    @Test
    fun `whose TV it is cannot be changed on the way`() =
        refused(come().replace(TvWire.SIGNATURE, "&stay=mine" + TvWire.SIGNATURE), why = "NOT_PAIRED")

    @Test
    fun `a phone whose visit is over gets no number, before the TV has looked`() {
        val once = once()
        memory.keep(PairedPhone("a", "Phone a", "secret-a", TvVisit(now - TvVisit.LONGEST_MS, usedMs = now)))

        refused(TvWire.path(TvWire.ONCE, "phone" to "a"), why = "NOT_PAIRED")
        refused(come(once), why = "NOT_PAIRED")
    }

    @Test
    fun `a TV that does not know the time yet opens nothing, and does not say that the visit is over`() {
        val once = once()
        val another = once()
        val began = now
        memory.keep(PairedPhone("a", "Phone a", "secret-a", TvVisit(began)))
        now = began - TvVisit.CLOCK_MAY_BE_OFF_MS - 1

        refused(TvWire.path(TvWire.ONCE, "phone" to "a"), why = "CLOCK_BEHIND")
        refused(come(once), why = "CLOCK_BEHIND")
        letsNobodyIn(home(once = another), why = "CLOCK_BEHIND")

        now = began
        assertEquals("with the time it opens again", 200, ask(come()).first)
    }

    @Test
    fun `a call heard on the network and said again is refused`() {
        val call = come()
        ask(call)
        invitations.clear()

        refused(call, why = "TOO_LATE")
    }

    @Test
    fun `a call signed too long ago is refused`() {
        val call = come()
        now += OneUseNumbers.LASTS_MS

        refused(call, why = "TOO_LATE")
    }

    private fun home(
        once: String = once(),
        secret: String = "secret-a",
        phone: String = "a",
        text: String = HomeKey.of("https://home.test", TOKEN)!!.written(),
        to: SealedTo = SealedTo.THE_TV,
    ): String {
        val sealed = TvSeal(secret, to, SealedFor.HOME_KEY).seal(once, text)
        return TvWire.path(TvWire.HOME, "phone" to phone, "once" to once, "sealed" to sealed)
    }

    private fun letsNobodyIn(path: String, why: String) {
        refused(path, why = why)
        assertTrue("$letIn", letIn.isEmpty())
    }

    @Test
    fun `a paired phone hands over what opens home, sealed, and it counts once`() {
        val call = home()
        assertFalse(TOKEN in call || "home.test" in call)

        assertEquals(200, ask(call).first)

        val (phone, key) = letIn.single()
        assertEquals(listOf("a", "https://home.test", TOKEN), listOf(phone, key.address, key.token))
        letIn.clear()
        letsNobodyIn(call, why = "TOO_LATE")
    }

    @Test
    fun `what opens home is refused from anybody else, changed on the way, or too late`() {
        letsNobodyIn(home(phone = "b"), why = "NOT_PAIRED")
        letsNobodyIn(home(secret = "secret-b"), why = "NOT_PAIRED")
        letsNobodyIn(home(to = SealedTo.THE_PHONE), why = "NOT_PAIRED")
        letsNobodyIn(home().let { it.dropLast(1) + if (it.last() == '0') '1' else '0' }, why = "NOT_PAIRED")
        letsNobodyIn(home().replace(Regex("once=[^&]*"), "once=${once()}"), why = "NOT_PAIRED")
        letsNobodyIn(TvWire.path(TvWire.HOME, "phone" to "a"), why = "NOT_PAIRED")
        letsNobodyIn(home(once = "a number it never gave"), why = "TOO_LATE")
        val late = home()
        now += OneUseNumbers.LASTS_MS
        letsNobodyIn(late, why = "TOO_LATE")
    }

    @Test
    fun `an address that is not safe is never called, though a paired phone sealed it`() {
        val plain = """{"address":"http://home.test","token":"$TOKEN"}"""
        letsNobodyIn(home(text = plain), why = "NOT_UNDERSTOOD")
        letsNobodyIn(home(text = "nonsense"), why = "NOT_UNDERSTOOD")
    }

    @Test
    fun `an unknown phone, a wrong secret and a changed call are all refused alike`() {
        assertEquals("the paired phone's own call is let in", 200, ask(come()).first)
        assertEquals(1, invitations.size)
        invitations.clear()

        refused(come(phone = "b"), why = "NOT_PAIRED")
        refused(come(secret = "secret-b"), why = "NOT_PAIRED")
        refused(come().replace("port=8765", "port=8080"), why = "NOT_PAIRED")
        refused(come().substringBefore(TvWire.SIGNATURE), why = "NOT_PAIRED")
    }

    @Test
    fun `only a paired phone gets a number to call with`() {
        refused(TvWire.ONCE, why = "NOT_PAIRED")
        refused(TvWire.path(TvWire.ONCE, "phone" to "b"), why = "NOT_PAIRED")
    }

    @Test
    fun `anything but the known calls is refused`() {
        refused("/totum-tv/run", why = "NOT_UNDERSTOOD")
        refused(TvWire.ABOUT, method = "POST", why = "NOT_UNDERSTOOD")
        refused(TvWire.PAIR_START + "?phone=%zz", why = "NOT_UNDERSTOOD")
        refused(TvWire.PAIR_FINISH + "?attempt=1&key=xyz&proof=1", why = "NOT_UNDERSTOOD")
    }

    @Test
    fun `only the local network comes in, and a caller who asks too often waits`() {
        val door = TvDoor { now }
        fun enter(address: String): Boolean = door.enter(InetAddress.getByName(address)).also { if (it) door.left() }

        assertFalse(enter("198.51.100.1"))
        assertTrue(enter("127.0.0.1"))
        repeat(TvDoor.AT_ONCE.toInt()) { assertTrue(enter("10.0.0.1")) }
        assertFalse(enter("10.0.0.1"))
        assertTrue(enter("10.0.0.2"))
        now += 1_000
        assertTrue(enter("10.0.0.1"))
    }

    @Test
    fun `only a few callers are inside at once`() {
        val door = TvDoor { now }
        val local = InetAddress.getByName("10.0.0.1")
        repeat(TvDoor.MOST_INSIDE) { assertTrue(door.enter(local)) }

        assertFalse(door.enter(local))
        door.left()
        assertTrue(door.enter(local))
    }

    private companion object {
        const val TOKEN = "a-token-made-for-this-test"
    }
}
