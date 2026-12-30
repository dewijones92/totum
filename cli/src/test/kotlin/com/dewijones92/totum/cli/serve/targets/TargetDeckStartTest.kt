package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.targets.CaptionsAsk
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetCaptions
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetTrouble
import com.dewijones92.totum.data.targets.TroubleKind
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class TargetDeckStartTest {

    private class Player : TargetPlayer {
        val requests = mutableListOf<PlayRequest>()
        var stops = 0
        var position: Long? = 1_000
        val captionsAsked = mutableListOf<String?>()
        var offered: List<String> = emptyList()
        var shown: String? = null
        var link: String? = null
        override fun linkReport(): String? = link
        override val captionsOffered: List<String> get() = offered
        override val captionsShown: String? get() = shown
        var goWithTheItem = false
        private var sent: String? = null
        override val captionsWaitForANewStart: Boolean get() = goWithTheItem && captionsAsked.lastOrNull() != sent
        val captionsChangedNow = mutableListOf<String?>()
        override fun showCaptions(language: String?) {
            captionsAsked += language
            captionsChangedNow += language
        }
        override fun captionsForTheNextStart(language: String?) {
            captionsAsked += language
        }
        override fun play(request: PlayRequest) {
            requests += request
            sent = captionsAsked.lastOrNull()
        }
        override fun pause(paused: Boolean) = Unit
        override fun seek(positionMs: Long) {
            position = positionMs
        }
        override fun volume(percent: Int) = Unit
        override val volumePercent: Int? = null
        override fun stop() {
            stops++
        }
        override val positionMs: Long? get() = position
        override val durationMs: Long? = 600_000
        override var onEnded: (failed: Boolean) -> Unit = {}
    }

    private class Link(var sink: String? = "bar-sink") : TargetLink {
        @Volatile var connects = 0
        var gate: CompletableDeferred<Unit>? = null
        var releases = 0
        var present = true
        override var unreachable: TargetTrouble? = null
        override suspend fun connect(): String? {
            connects++
            gate?.await()
            return sink
        }
        override suspend fun release() {
            releases++
        }
        override suspend fun presence(): LinkPresence = if (present) LinkPresence.Present else LinkPresence.Gone
    }

    private class Sounds : TargetSounds {
        val asked: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
        var backOffUntil: Long? = null
        var refuse: Set<String> = emptySet()
        var fail = false
        override suspend fun urlFor(item: PlayableItem, picture: Boolean): String? {
            asked += item.item.id.value
            if (fail) error("the look-up broke")
            return item.item.id.value.takeIf { it !in refuse && backOffUntil == null }?.let { "https://sound/$it" }
        }
        override fun whyNone(item: PlayableItem): String = "it is not on this Pi"
        override fun refusedUntil(item: PlayableItem): Long? = backOffUntil
        val accountPlace = mutableMapOf<String, Long>()
        override fun resumeFor(item: PlayableItem): Long? = accountPlace[item.item.id.value]
    }

    private val player = Player()
    private val link = Link()
    private val sounds = Sounds()
    private val file = Files.createTempDirectory("deck-start").toFile().resolve("bar.json")
    private var now = 1_000_000L

    private fun deck(kind: TargetKind = TargetKind.SPEAKER) = TargetDeck(
        Target("bar", "LG soundbar", kind),
        player,
        link,
        sounds,
        file,
        clock = { now },
    )

    private fun item(id: String, kind: MediaContentKind = MediaContentKind.STANDARD): BackupItem = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("feed"),
            "Blonk $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
            contentKind = kind,
        ),
        PlayHandle.Podcast(),
    ).toBackup()

    private fun send(vararg ids: String, mode: QueueMode = QueueMode.REPLACE) =
        TargetQueueRequest(ids.map(::item), mode)

    @Test
    fun `a request is accepted at once and says it is starting, then the start plays it`() = runBlocking {
        val deck = deck()

        val accepted = deck.accept(send("a", "b")) as EnqueueResult.Accepted

        assertTrue(accepted.state.starting)
        assertFalse(accepted.state.playing)
        assertEquals(listOf("a", "b"), accepted.state.entries.map { it.item.itemId })
        assertTrue("nothing was looked up or connected yet", sounds.asked.isEmpty() && link.connects == 0)

        deck.startPending()

        val after = deck.state()
        assertFalse(after.starting)
        assertTrue(after.playing)
        assertEquals(1, player.requests.size)
    }

    @Test
    fun `a slow link does not hold the answer, and the state keeps saying starting until it connects`() = runBlocking {
        link.gate = CompletableDeferred()
        val deck = deck()

        deck.accept(send("a"))
        val start = async(Dispatchers.Default) { deck.startPending() }
        Thread.sleep(200)

        assertTrue(deck.state().starting)
        assertFalse(deck.state().playing)

        link.gate?.complete(Unit)
        start.await()
        assertFalse(deck.state().starting)
        assertTrue(deck.state().playing)
    }

    @Test
    fun `the look-up runs while the link is still coming up, and is not asked twice`() = runBlocking {
        val deck = deck()
        val start = startWaitingOnTheLink(deck, "a")
        awaitTheLookUp()

        assertEquals("the look-up waited for the link", listOf("a"), sounds.asked.toList())
        assertTrue("nothing plays before the link arrives", player.requests.isEmpty())

        finishLinking(start)

        assertEquals(1, player.requests.size)
        assertEquals("the look-up was repeated after the link", listOf("a"), sounds.asked.toList())
    }

    @Test
    fun `a look-up that threw beside the link fails the start the same way a late one did`() = runBlocking {
        val deck = deck()
        sounds.fail = true
        val start = startWaitingOnTheLink(deck, "a")

        finishLinking(start)

        assertFalse(deck.state().playing)
        assertEquals(TroubleKind.COULD_NOT_PLAY, deck.state().trouble?.kind)
        assertTrue(player.requests.isEmpty())
    }

    private fun CoroutineScope.startWaitingOnTheLink(deck: TargetDeck, vararg ids: String): Deferred<Unit> {
        link.gate = CompletableDeferred()
        runBlocking { deck.accept(send(*ids)) }
        val start = async(Dispatchers.Default) { deck.startPending() }
        repeat(100) { if (link.connects == 0) Thread.sleep(20) }
        assertEquals("the start never reached the link", 1, link.connects)
        return start
    }

    private fun awaitTheLookUp() {
        repeat(LOOK_UP_POLLS) { if (sounds.asked.isEmpty()) Thread.sleep(LOOK_UP_POLL_MS) }
        assertTrue("the look-up beside the link never began", sounds.asked.isNotEmpty())
    }

    private suspend fun finishLinking(start: Deferred<Unit>) {
        link.gate?.complete(Unit)
        start.await()
    }

    @Test
    fun `a stop while the link is coming up means nothing plays when it arrives`() = runBlocking {
        val deck = deck()
        val start = startWaitingOnTheLink(deck, "a")

        deck.control(TargetControl(TargetAction.STOP))
        assertFalse("stop says it is no longer starting", deck.state().starting)
        finishLinking(start)

        assertTrue("it played ${player.requests.map { it.url }}", player.requests.isEmpty())
        assertFalse(deck.state().playing)
        assertFalse(deck.state().starting)
        assertEquals("the speaker that linked for nothing is handed back", 1, link.releases)
    }

    @Test
    fun `a pause while the link is coming up means nothing plays when it arrives`() = runBlocking {
        val deck = deck()
        val start = startWaitingOnTheLink(deck, "a")

        deck.control(TargetControl(TargetAction.PAUSE))
        finishLinking(start)

        assertTrue("it played ${player.requests.map { it.url }}", player.requests.isEmpty())
        assertFalse(deck.state().playing)
        assertFalse(deck.state().starting)
    }

    @Test
    fun `removing the item that is waiting for the link means nothing plays when it arrives`() = runBlocking {
        val deck = deck()
        val start = startWaitingOnTheLink(deck, "a")

        deck.control(TargetControl(TargetAction.REMOVE, itemIds = listOf("a")))
        assertFalse("the start of a removed item is called off at once", deck.state().starting)
        finishLinking(start)

        assertTrue("it played ${player.requests.map { it.url }}", player.requests.isEmpty())
        assertFalse(deck.state().playing)
        assertFalse(deck.state().starting)
    }

    @Test
    fun `removing another item while the link comes up does not send the start to the wrong item`() = runBlocking {
        val deck = deck()
        link.gate = CompletableDeferred()
        deck.accept(TargetQueueRequest(listOf(item("a"), item("b")), QueueMode.REPLACE, startItemId = "b"))
        val start = async(Dispatchers.Default) { deck.startPending() }
        repeat(100) { if (link.connects == 0) Thread.sleep(20) }

        deck.control(TargetControl(TargetAction.REMOVE, itemIds = listOf("a")))
        finishLinking(start)

        assertEquals(listOf("https://sound/b"), player.requests.map { it.url })
        assertEquals(0, deck.state().at)
    }

    @Test
    fun `a lost connection while the link is coming up means nothing plays when it arrives`() = runBlocking {
        val deck = deck(TargetKind.TV)
        val start = startWaitingOnTheLink(deck, "a")

        deck.lost("the connection to LG soundbar was LOST")
        finishLinking(start)

        assertTrue("it played ${player.requests.map { it.url }}", player.requests.isEmpty())
        assertFalse(deck.state().playing)
        assertFalse(deck.state().starting)
    }

    @Test
    fun `a sent item withdrawn while it is the one playing stops, and does not move on to what was queued before`() =
        runBlocking {
            val deck = deck()
            deck.enqueue(send("x", "y"))
            deck.enqueue(TargetQueueRequest(listOf(item("a")), QueueMode.PLAY))
            assertEquals(listOf("https://sound/x", "https://sound/a"), player.requests.map { it.url })

            val state = deck.control(TargetControl(TargetAction.REMOVE, itemIds = listOf("a"), stopIfCurrent = true))

            assertEquals(2, player.requests.size)
            assertFalse(state.playing)
            assertEquals(listOf("x", "y"), state.entries.map { it.item.itemId })
        }

    @Test
    fun `removing the playing item without the withdraw flag still moves on to the next`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("x", "y"))
        deck.enqueue(TargetQueueRequest(listOf(item("a")), QueueMode.PLAY))

        deck.control(TargetControl(TargetAction.REMOVE, itemIds = listOf("a")))

        assertEquals("https://sound/y", player.requests.last().url)
        assertTrue(deck.state().playing)
    }

    @Test
    fun `a speaker that has gone when the player ends is not run through the rest of the queue`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a", "b", "c"))
        player.position = 31_000
        link.present = false
        sounds.asked.clear()

        deck.ended(failed = true)

        val state = deck.state()
        assertEquals("only a was ever played", 1, player.requests.size)
        assertTrue("nothing else was looked up: ${sounds.asked}", sounds.asked.isEmpty())
        assertFalse(state.playing)
        assertEquals("it keeps its place on a", 0, state.at)
        assertEquals(31_000, state.positionMs)
        assertEquals(TroubleKind.NOT_CONNECTED, state.trouble?.kind)
        assertEquals("a", state.trouble?.itemId)
        assertEquals("📶 Couldn't reach LG soundbar: it's off or out of range", state.problem)
    }

    @Test
    fun `a speaker that is still there when an item ends carries on to the next`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a", "b"))
        now += 5_000

        deck.ended(failed = false)

        assertEquals(2, player.requests.size)
        assertTrue(deck.state().playing)
    }

    @Test
    fun `an unreachable target plays nothing, though its stream was looked up beside the link`() = runBlocking {
        link.sink = null
        val deck = deck()
        val start = startWaitingOnTheLink(deck, "a", "b")
        awaitTheLookUp()

        finishLinking(start)

        assertEquals("looked up once, beside the link, and not again", listOf("a"), sounds.asked.toList())
        assertTrue(player.requests.isEmpty())
        assertEquals(TroubleKind.NOT_CONNECTED, deck.state().trouble?.kind)
        assertEquals("📶 Couldn't reach LG soundbar: it's off or out of range", deck.state().problem)
        assertFalse(deck.state().playing)
        assertFalse(deck.state().starting)
        assertEquals(0, deck.state().at)
    }

    @Test
    fun `an unreachable target holds the place of the item it was asked for, not of the one before`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))
        player.position = 31_000
        deck.lost("LOST")
        player.position = null
        link.sink = null

        deck.enqueue(TargetQueueRequest(listOf(item("b")), QueueMode.REPLACE, startAtMs = 134_221))
        assertEquals(134_221, deck.state().positionMs)

        deck.enqueue(send("c"))
        assertEquals(0, deck.state().positionMs)

        link.sink = "bar-sink"
        deck.control(TargetControl(TargetAction.PLAY))

        assertEquals("c", player.requests.last().itemId)
        assertEquals(0, player.requests.last().startAtMs)
    }

    @Test
    fun `an item passed over does not hand its place to the next one`() = runBlocking {
        sounds.refuse = setOf("a")
        val deck = deck()

        deck.enqueue(TargetQueueRequest(listOf(item("a"), item("b")), QueueMode.REPLACE, startAtMs = 134_221))

        assertEquals("b", player.requests.single().itemId)
        assertEquals(0, player.requests.single().startAtMs)
    }

    @Test
    fun `an item after one passed over begins where the account says, when no place was asked for`() = runBlocking {
        sounds.refuse = setOf("a")
        sounds.accountPlace["a"] = 115_000
        sounds.accountPlace["b"] = 50_000

        deck().enqueue(send("a", "b"))

        assertEquals(50_000, player.requests.single().startAtMs)
    }

    @Test
    fun `a speaker that is switched on by hand says so`() = runBlocking {
        link.sink = null
        link.unreachable = TargetTrouble(TroubleKind.SWITCH_ON)
        val deck = deck()

        deck.enqueue(send("a"))

        assertEquals("🔌 Switch LG soundbar on, then try again", deck.state().problem)
        assertEquals(TroubleKind.SWITCH_ON, deck.state().trouble?.kind)
    }

    @Test
    fun `an item with no stream is a structured problem naming the item and the reason`() = runBlocking {
        sounds.refuse = setOf("a")
        val deck = deck()

        deck.enqueue(send("a", "b"))

        val state = deck.state()
        assertTrue(state.playing)
        assertEquals(TroubleKind.COULD_NOT_PLAY, state.trouble?.kind)
        assertEquals("a", state.trouble?.itemId)
        assertEquals("it is not on this Pi", state.trouble?.reason)
        assertEquals("❌ Couldn't play Blonk a: it is not on this Pi", state.problem)
    }

    @Test
    fun `live on a speaker while YouTube is refusing the Pi says when to try again`() = runBlocking {
        sounds.backOffUntil = 1_700_000_000_000
        val deck = deck()

        deck.enqueue(send("live", mode = QueueMode.REPLACE))

        val trouble = deck.state().trouble
        assertEquals(TroubleKind.YOUTUBE_BACKOFF, trouble?.kind)
        assertEquals(1_700_000_000_000, trouble?.untilMs)
        assertTrue(deck.state().problem!!.startsWith("⏳ YouTube is refusing the Pi for now; try again around "))
        assertFalse(deck.state().playing)
    }

    @Test
    fun `a failed item is a structured problem with the player's reason`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))
        now += 5_000

        deck.ended(failed = true)

        assertEquals(TroubleKind.COULD_NOT_PLAY, deck.state().trouble?.kind)
        assertEquals("a", deck.state().trouble?.itemId)
        assertEquals("the player stopped with an error", deck.state().trouble?.reason)
    }

    @Test
    fun `a start that names no place begins where the account says it was`() = runBlocking {
        sounds.accountPlace["a"] = 115_000
        val deck = deck()

        deck.enqueue(send("a"))

        assertEquals(115_000, player.requests.last().startAtMs)
    }

    @Test
    fun `an explicit zero begins from the start even when the account has a place`() = runBlocking {
        sounds.accountPlace["a"] = 115_000

        deck().enqueue(TargetQueueRequest(listOf(item("a")), QueueMode.PLAY, startAtMs = 0))

        assertEquals(0, player.requests.last().startAtMs)
    }

    @Test
    fun `a place the phone asked for beats the account's`() = runBlocking {
        sounds.accountPlace["a"] = 115_000

        deck().enqueue(TargetQueueRequest(listOf(item("a")), QueueMode.PLAY, startAtMs = 134_221))

        assertEquals(134_221, player.requests.last().startAtMs)
    }

    @Test
    fun `a start that names no place and has no account place begins at zero`() = runBlocking {
        deck().enqueue(send("a"))

        assertEquals(0, player.requests.last().startAtMs)
    }

    @Test
    fun `the account's place is not used for a live item or for a jump to another item`() = runBlocking {
        sounds.accountPlace["live"] = 90_000
        sounds.accountPlace["b"] = 50_000
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(item("live", MediaContentKind.LIVE), item("b")), QueueMode.REPLACE))
        assertEquals(0, player.requests.last().startAtMs)

        deck.control(TargetControl(TargetAction.NEXT))

        assertEquals(0, player.requests.last().startAtMs)
    }

    @Test
    fun `stop then play resumes the item where it was, not from the start`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a", "b"))
        player.position = 42_000

        deck.control(TargetControl(TargetAction.STOP))
        player.position = null
        assertEquals(42_000, deck.state().positionMs)
        deck.control(TargetControl(TargetAction.PLAY))

        assertEquals(2, player.requests.size)
        assertEquals(42_000, player.requests.last().startAtMs)
        assertEquals(player.requests.first().url, player.requests.last().url)
    }

    @Test
    fun `a restart keeps the place, and play carries on from it`() = runBlocking {
        val first = deck()
        first.enqueue(send("a", "b"))
        player.position = 77_000
        first.tick()
        player.position = null

        val again = deck()
        assertEquals(77_000, again.state().positionMs)
        assertFalse(again.state().playing)
        again.control(TargetControl(TargetAction.PLAY))

        assertEquals(77_000, player.requests.last().startAtMs)
    }

    @Test
    fun `a live item resumes at the edge, never at a saved second`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(item("live", MediaContentKind.LIVE)), QueueMode.REPLACE))
        player.position = 90_000

        deck.control(TargetControl(TargetAction.STOP))
        deck.control(TargetControl(TargetAction.PLAY))

        assertEquals(0, player.requests.last().startAtMs)
    }

    @Test
    fun `an item that played to the end does not resume at its end`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))
        player.position = 599_000
        now += 10_000

        deck.ended(failed = false)
        deck.control(TargetControl(TargetAction.PLAY))

        assertEquals(0, player.requests.last().startAtMs)
    }

    @Test
    fun `a lost connection on a browser says it was closed, not that a TV was switched off`() = runBlocking {
        val deck = deck(TargetKind.BROWSER)
        deck.enqueue(send("a", "b"))

        deck.lost("the browser page was closed")

        val state = deck.state()
        assertEquals(TroubleKind.SWITCHED_OFF, state.trouble?.kind)
        assertEquals("🖥️ LG soundbar was closed", state.problem)
        assertFalse(state.playing)
    }

    @Test
    fun `skipping to another item starts it from the beginning`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a", "b"))
        player.position = 30_000

        deck.control(TargetControl(TargetAction.NEXT))

        assertEquals(0, player.requests.last().startAtMs)
    }

    @Test
    fun `a lost connection stops the deck, keeps its place and says the TV was switched off`() = runBlocking {
        val deck = deck(TargetKind.TV)
        deck.enqueue(send("a", "b"))
        player.position = 31_000
        val stopsBefore = player.stops

        deck.lost("the connection to LG TV was LOST")

        val state = deck.state()
        assertFalse(state.playing)
        assertEquals(0, state.at)
        assertEquals(31_000, state.positionMs)
        assertEquals(TroubleKind.SWITCHED_OFF, state.trouble?.kind)
        assertEquals("📺 LG soundbar was switched off", state.problem)
        assertEquals(stopsBefore + 1, player.stops)
        assertEquals("a", state.trouble?.itemId)
    }

    @Test
    fun `play after a lost connection connects again and resumes at the saved place`() = runBlocking {
        val deck = deck(TargetKind.TV)
        deck.enqueue(send("a", "b"))
        player.position = 31_000
        deck.lost("LOST")
        val connectsBefore = link.connects

        deck.control(TargetControl(TargetAction.PLAY))

        assertEquals(connectsBefore + 1, link.connects)
        assertEquals(31_000, player.requests.last().startAtMs)
        assertTrue(deck.state().playing)
        assertNull(deck.state().trouble)
    }

    @Test
    fun `a lost connection with nothing playing changes nothing`() = runBlocking {
        val deck = deck(TargetKind.TV)

        deck.lost("LOST")

        assertNull(deck.state().trouble)
    }

    @Test
    fun `no progress for twenty seconds while playing is a problem, and moving again clears it`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))
        deck.watch()
        now += 10_000
        deck.watch()
        assertNull("ten seconds is not a stall", deck.state().trouble)

        now += 11_000
        deck.watch()
        assertEquals(TroubleKind.STALLED, deck.state().trouble?.kind)
        assertEquals("a", deck.state().trouble?.itemId)
        assertTrue(deck.state().playing)

        player.position = 5_000
        deck.watch()
        assertNull(deck.state().trouble)
    }

    @Test
    fun `a paused deck is never stalled`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))
        deck.control(TargetControl(TargetAction.PAUSE))

        deck.watch()
        now += 60_000
        deck.watch()

        assertNull(deck.state().trouble)
    }

    @Test
    fun `items can be removed by their ids, even when the queue moved under the phone`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a", "b", "c", "d"))

        deck.control(TargetControl(TargetAction.REMOVE, itemIds = listOf("b", "d", "zzz")))

        assertEquals(listOf("a", "c"), deck.state().entries.map { it.item.itemId })
        assertEquals("a", deck.state().current?.item?.itemId)
    }

    @Test
    fun `removing the playing item by id moves on to the next`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a", "b", "c"))

        deck.control(TargetControl(TargetAction.REMOVE, itemIds = listOf("a", "b")))

        assertEquals(listOf("c"), deck.state().entries.map { it.item.itemId })
        assertEquals("c", deck.state().current?.item?.itemId)
        assertTrue(deck.state().playing)
    }

    @Test
    fun `a wake that failed while a start waited does not outlive the start that then plays`() = runBlocking {
        val deck = deck(TargetKind.TV)
        link.sink = null
        link.unreachable = TargetTrouble(TroubleKind.WONT_WAKE, reason = "❌ LG soundbar didn't wake")
        deck.accept(send("a"))

        deck.control(TargetControl(TargetAction.WAKE))
        assertEquals("❌ LG soundbar didn't wake", deck.state().problem)

        link.sink = "bar-sink"
        deck.startPending()

        assertTrue(deck.state().playing)
        assertNull("the wake failed, then the start played: ${deck.state().problem}", deck.state().problem)
        assertNull(deck.state().trouble)
    }

    @Test
    fun `a problem about the item itself survives the next item starting to play`() = runBlocking {
        val deck = deck()
        sounds.refuse = setOf("a")
        deck.enqueue(send("a", "b"))

        assertTrue(deck.state().playing)
        assertEquals("b", deck.state().current?.item?.itemId)
        assertEquals(TroubleKind.COULD_NOT_PLAY, deck.state().trouble?.kind)
    }

    @Test
    fun `captions are on in English until told otherwise, and every item that starts is told so`() = runBlocking {
        val deck = deck(TargetKind.TV)

        deck.enqueue(send("a", "b"))
        deck.control(TargetControl(TargetAction.NEXT))

        assertEquals(listOf<String?>("en", "en"), player.captionsAsked)
        assertEquals("what played before is left alone", emptyList<String?>(), player.captionsChangedNow)
        assertEquals(TargetCaptions(on = true, language = "en"), deck.state().captions)
    }

    @Test
    fun `switching captions off from the phone stays off for the next item and across a restart`() = runBlocking {
        val deck = deck(TargetKind.TV)
        deck.enqueue(send("a", "b"))

        deck.control(TargetControl(TargetAction.CAPTIONS, captions = CaptionsAsk(on = false)))
        deck.control(TargetControl(TargetAction.NEXT))

        assertEquals(listOf<String?>("en", null, null), player.captionsAsked)
        assertEquals("only the change itself is for what plays", listOf<String?>(null), player.captionsChangedNow)
        assertFalse(deck.state().captions.on)
        assertFalse("the choice is kept on disk", deck(TargetKind.TV).state().captions.on)
    }

    @Test
    fun `a language chosen on the phone carries to the next item and is remembered`() = runBlocking {
        val deck = deck(TargetKind.TV)
        deck.enqueue(send("a", "b"))

        deck.control(TargetControl(TargetAction.CAPTIONS, captions = CaptionsAsk(on = true, language = "cy")))
        deck.control(TargetControl(TargetAction.NEXT))

        assertEquals(listOf<String?>("en", "cy", "cy"), player.captionsAsked)
        assertEquals("cy", deck(TargetKind.TV).state().captions.language)
    }

    @Test
    fun `captions that go with the film send it again at its place, and only when they are others`() = runBlocking {
        val deck = deck(TargetKind.TV)
        player.goWithTheItem = true
        deck.enqueue(send("a", "b"))
        assertEquals("the first item has them from its start", 1, player.requests.size)
        player.position = 90_000

        deck.control(TargetControl(TargetAction.CAPTIONS, captions = CaptionsAsk(on = true, language = "cy")))
        assertEquals(listOf(0L, 90_000L), player.requests.map { it.startAtMs })
        assertEquals(listOf("a", "a"), player.requests.map { it.itemId })

        deck.control(TargetControl(TargetAction.CAPTIONS, captions = CaptionsAsk(on = true, language = "cy")))
        assertEquals("the same ones again", 2, player.requests.size)
    }

    @Test
    fun `captions changed while it is paused wait until it plays on`() = runBlocking {
        val deck = deck(TargetKind.TV)
        player.goWithTheItem = true
        deck.enqueue(send("a"))
        deck.control(TargetControl(TargetAction.PAUSE))

        deck.control(TargetControl(TargetAction.CAPTIONS, captions = CaptionsAsk(on = false)))
        assertEquals("a paused TV is left alone", 1, player.requests.size)

        deck.control(TargetControl(TargetAction.PLAY))
        assertEquals(2, player.requests.size)
        assertNull(player.captionsAsked.last())
    }

    @Test
    fun `what the player offers and shows is what the state says`() = runBlocking {
        val deck = deck(TargetKind.TV)
        player.offered = listOf("en", "cy")
        player.shown = "cy"

        assertEquals(listOf("en", "cy"), deck.state().captions.offered)
        assertEquals("cy", deck.state().captions.shown)
    }

    @Test
    fun `while a speaker plays its link is logged once per tick with the reconnects and drops counted`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))
        player.link = "rssi=-13 lq=255 tx=12 (host sample 3s old), underruns=0 since the last line (0 in this play)"
        val lines = CopyOnWriteArrayList<String>()
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
        try {
            deck.tick()
        } finally {
            Diag.sink = before
        }

        val line = lines.single { "dewidebug bar: link" in it }
        assertTrue(line, "rssi=-13 lq=255" in line)
        assertTrue(line, "keep-awake reconnects n/a done and n/a failed, connection drops while playing: 0" in line)
    }

    @Test
    fun `a connection lost while playing is counted as a drop in the next link line`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))
        deck.lost("it went out of range")
        deck.enqueue(send("b"))
        player.link = "rssi=-60"
        val lines = CopyOnWriteArrayList<String>()
        val before = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
        try {
            deck.tick()
        } finally {
            Diag.sink = before
        }

        assertTrue(lines.toString(), lines.any { "connection drops while playing: 1" in it })
    }

    private companion object {
        const val LOOK_UP_POLLS = 100
        const val LOOK_UP_POLL_MS = 20L
    }
}
