package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.targets.CarriedOn
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAsk
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.RepeatMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TargetDeckLaterItemsTest {

    private class Device : TargetPlayer {
        val requests = mutableListOf<PlayRequest>()
        var takesPlaces = true
        var sounds = true
        override var positionMs: Long? = null
        override var durationMs: Long = HOUR
        override val volumePercent: Int? = null
        override var onEnded: (failed: Boolean) -> Unit = {}

        override fun play(request: PlayRequest) {
            requests += request
            positionMs = when {
                !sounds -> null
                takesPlaces -> request.startAtMs
                else -> 0
            }
        }

        override fun pause(paused: Boolean) = Unit

        override fun seek(positionMs: Long) {
            this.positionMs = positionMs
        }

        override fun volume(percent: Int) = Unit

        override fun stop() {
            positionMs = null
        }
    }

    private var now = 1_700_000_000_000L
    private val player = Device()
    private val dir = Files.createTempDirectory("deck-later").toFile()
    private var file = File(dir, "target-bar.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val without = mutableSetOf<String>()
    private val sounds = TargetSounds { item, _ ->
        item.item.id.value.takeIf { it !in without }?.let { "https://sound/$it" }
    }
    private val reported = mutableListOf<Pair<String, Long>>()
    private val keeper = DevicePlacesKeeper.open(File(dir, "places.jsonl")) { now }
    private val me = Requester("me", "My phone")

    @After
    fun stop() = scope.cancel()

    private fun deck() = TargetDeck(
        speaker(),
        player,
        ConnectingLink(),
        sounds,
        file,
        reporter = { entry, positionMs, _, _ -> reported += entry.item.itemId to positionMs },
        ownerId = { me.id },
        clock = { now },
        places = keeper,
        scope = scope,
    )

    private fun anotherDeck(): TargetDeck {
        file = Files.createTempFile(dir.toPath(), "target", ".json").toFile().also { it.delete() }
        return deck()
    }

    private suspend fun TargetDeck.send(
        vararg items: BackupItem,
        places: Map<String, Long>? = mapOf("b" to TWELVE),
        mode: QueueMode = QueueMode.REPLACE,
        group: String = "g",
        startAtMs: Long? = null,
        from: Requester? = me,
        loop: Boolean = false,
        repeat: RepeatMode? = null,
    ) = enqueue(
        TargetQueueRequest(
            items.toList(),
            mode,
            groupId = group,
            from = from,
            startAtMs = startAtMs,
            places = places,
            loop = loop,
            repeat = repeat,
        ),
    )

    private suspend fun aThenB() = anotherDeck().apply { send(podcastItem("a"), podcastItem("b")) }

    private suspend fun TargetDeck.playsTo(ms: Long) {
        now += MINUTE
        player.positionMs = ms
        tick()
    }

    private suspend fun TargetDeck.press(action: TargetAction) = control(TargetControl(action))

    private suspend fun TargetDeck.tap(index: Int) = control(TargetControl(TargetAction.JUMP, index = index))

    private suspend fun TargetDeck.edit(edit: QueueEdit) = control(TargetControl(TargetAction.EDIT, edit = edit))

    private fun lastStart() = player.requests.last().let { it.itemId to it.startAtMs }

    private fun row(id: String): DevicePlace = keeper.answer(DevicePlacesAsk("me", 0)).places.single { it.itemId == id }

    private fun begun(id: String) = row(id).let { listOf(it.beganFromMs, it.wentOnFromMs, it.wentOnAtMs) }

    @Test
    fun `however a half-heard later item is reached, it starts at the phone's place`() = runBlocking {
        val ways = mapOf<String, suspend TargetDeck.() -> Unit>(
            "the one before ended" to { ended(failed = false) },
            "the one before failed" to {
                playsTo(MINUTE)
                ended(failed = true)
            },
            "Next" to { press(TargetAction.NEXT) },
            "a tap" to { tap(1) },
            "Play instead" to { edit(QueueEdit.PlayInstead("b")) },
            "the playing item was removed" to { edit(QueueEdit.Remove(listOf("a"))) },
            "the paused item was removed, then Play" to {
                press(TargetAction.PAUSE)
                edit(QueueEdit.Remove(listOf("a")))
                press(TargetAction.PLAY)
            },
        )
        ways.forEach { (way, reach) ->
            val deck = aThenB()
            assertEquals("a" to 0L, lastStart())

            deck.reach()

            assertEquals(way, "b" to TWELVE, lastStart())
        }
    }

    @Test
    fun `Previous reaches it at its place too, and so does one that is passed over before it`() = runBlocking {
        val deck = deck()
        deck.send(podcastItem("b"), podcastItem("a"), startAtMs = 0)
        deck.press(TargetAction.NEXT)
        deck.tap(0)
        assertEquals("begun at its start and left at once, so no place is held", "b" to 0L, lastStart())

        without += "x"
        deck.send(podcastItem("a"), podcastItem("x"), podcastItem("b"))
        deck.press(TargetAction.NEXT)
        assertEquals("b" to TWELVE, lastStart())
        deck.press(TargetAction.NEXT)
        deck.press(TargetAction.PREVIOUS)
        assertEquals("x has no stream, so b again, where it was", "b" to TWELVE, lastStart())
    }

    @Test
    fun `shuffle and play a group starts whichever comes first at its own place`() = runBlocking {
        val both = mapOf("a" to 60_000L, "b" to TWELVE)
        val deck = deck()
        deck.send(podcastItem("x"), places = emptyMap(), group = "other")
        deck.send(podcastItem("a"), podcastItem("b"), places = both, mode = QueueMode.END)

        deck.edit(QueueEdit.ShuffleAndPlayGroup("g", seed = 7))

        val (id, at) = lastStart()
        assertEquals("$id", both[id], at)
    }

    @Test
    fun `a device at rest shows the place and Play starts there, also after the Pi started again`() = runBlocking {
        val deck = aThenB()
        val whenAEnds = TargetSleepAsk(SleepKind.AFTER_ITEMS, itemIds = listOf("a"))
        deck.control(TargetControl(TargetAction.SLEEP, sleep = whenAEnds))
        deck.ended(failed = false)
        assertEquals("b was not started", 1, player.requests.size)
        assertEquals(TWELVE, deck.state().positionMs)

        val again = deck()
        assertEquals(TWELVE, again.state().positionMs)
        again.press(TargetAction.PLAY)

        assertEquals("b" to TWELVE, lastStart())
        assertEquals(CarriedOn("b", TWELVE, "My phone"), again.state().carriedOn)
    }

    @Test
    fun `the places come back after the Pi started again`() = runBlocking {
        aThenB()

        val again = deck()
        assertEquals(mapOf("b" to TWELVE), again.state().startsAt)
        again.press(TargetAction.NEXT)

        assertEquals("b" to TWELVE, lastStart())
    }

    @Test
    fun `an item left at 14 minutes goes on from there, and one heard to its end starts over`() = runBlocking {
        val deck = aThenB()
        deck.playsTo(FOURTEEN)
        deck.press(TargetAction.NEXT)
        assertEquals("a was sent without a place", mapOf("a" to FOURTEEN), deck.state().startsAt)
        deck.playsTo(30 * MINUTE)
        deck.tap(0)
        assertEquals("a" to FOURTEEN, lastStart())
        assertEquals(CarriedOn("a", FOURTEEN), deck.state().carriedOn)

        deck.ended(failed = false)
        assertEquals("b" to 30 * MINUTE, lastStart())
        deck.tap(0)

        assertEquals("a" to 0L, lastStart())
        assertNull(deck.state().carriedOn)
    }

    @Test
    fun `a short video that fails unheard keeps the phone's place, and starts over after five more tries`() =
        runBlocking {
            val id = "dQw4w9WgXcQ"
            val four = 4 * MINUTE
            val deck = deck()
            deck.send(podcastItem("a"), youtubeItem(id), podcastItem("c"), places = mapOf(id to four))
            deck.playsTo(MINUTE)
            player.durationMs = 8 * MINUTE
            player.sounds = false
            deck.press(TargetAction.NEXT)
            deck.ended(failed = true)
            assertEquals(mapOf("a" to MINUTE, id to four), deck.state().startsAt)

            repeat(5) {
                deck.tap(1)
                assertEquals(id to four, lastStart())
                assertEquals(CarriedOn(id, four, "My phone"), deck.state().carriedOn)
                deck.ended(failed = true)
            }
            deck.tap(1)

            assertEquals(id to 0L, lastStart())
        }

    @Test
    fun `the item that is playing starts over on Previous or a tap, and when it repeats`() = runBlocking {
        val deck = deck()
        deck.send(podcastItem("b"), podcastItem("a"), startAtMs = TWELVE)
        assertEquals("b" to TWELVE, lastStart())
        deck.playsTo(FOURTEEN)
        deck.press(TargetAction.PREVIOUS)
        assertEquals("b" to 0L, lastStart())
        deck.playsTo(FOURTEEN)
        deck.tap(0)
        assertEquals("b" to 0L, lastStart())

        deck.send(podcastItem("b"), startAtMs = TWELVE, repeat = RepeatMode.ONE)
        deck.playsTo(HOUR)
        deck.ended(failed = false)

        assertEquals("b" to 0L, lastStart())
    }

    @Test
    fun `a removal that is undone brings the place back`() = runBlocking {
        val deck = aThenB()
        val removed = deck.edit(QueueEdit.Remove(listOf("b")))
        assertEquals(emptyMap<String, Long>(), removed.startsAt)

        deck.control(TargetControl(TargetAction.UNDO, revision = removed.revision))
        deck.press(TargetAction.NEXT)

        assertEquals("b" to TWELVE, lastStart())
    }

    @Test
    fun `sent again, the phone's place wins unless it is the one it sent before`() = runBlocking {
        val sentAgain = listOf(TWELVE to 20 * MINUTE, 30 * MINUTE to 30 * MINUTE, null to 0L)
        sentAgain.forEach { (phone, start) ->
            val deck = aThenB()
            deck.press(TargetAction.NEXT)
            deck.playsTo(20 * MINUTE)

            deck.send(podcastItem("a"), podcastItem("b"), places = listOfNotNull(phone?.let { "b" to it }).toMap())
            deck.press(TargetAction.NEXT)

            assertEquals("the phone sent $phone", "b" to start, lastStart())
        }
    }

    @Test
    fun `sent again without the place it had, it starts over, also when it broke off before, heard or not`() =
        runBlocking {
            val items = arrayOf(podcastItem("a"), podcastItem("b"), podcastItem("c"))
            for (heard in listOf(false, true)) {
                player.sounds = true
                val deck = anotherDeck()
                deck.send(*items)
                deck.playsTo(MINUTE)
                player.sounds = heard
                deck.press(TargetAction.NEXT)
                if (heard) deck.playsTo(20 * MINUTE)
                deck.ended(failed = true)
                val broke = if (heard) 20 * MINUTE else TWELVE
                assertEquals("heard=$heard", mapOf("a" to MINUTE, "b" to broke), deck.state().startsAt)

                deck.send(*items, places = emptyMap())
                assertEquals("heard=$heard", emptyMap<String, Long>(), deck.state().startsAt)
                deck.press(TargetAction.NEXT)

                assertEquals("heard=$heard", "b" to 0L, lastStart())
            }
        }

    @Test
    fun `sent again to start with, it starts where the phone shows it and says so, also at the same place`() =
        runBlocking {
            val deck = anotherDeck()
            val atTwelve = mapOf("b" to TWELVE)
            deck.send(podcastItem("b"), podcastItem("a"), places = atTwelve, startAtMs = TWELVE)
            deck.playsTo(FOURTEEN)

            deck.send(podcastItem("b"), podcastItem("a"), places = atTwelve, startAtMs = TWELVE)
            assertEquals("b" to TWELVE, lastStart())
            assertEquals(CarriedOn("b", TWELVE, "My phone"), deck.state().carriedOn)

            deck.playsTo(16 * MINUTE)
            deck.press(TargetAction.NEXT)
            assertEquals(mapOf("b" to 16 * MINUTE), deck.state().startsAt)
            deck.press(TargetAction.PREVIOUS)
            assertEquals("b" to 16 * MINUTE, lastStart())
            assertEquals(CarriedOn("b", 16 * MINUTE), deck.state().carriedOn)
        }

    @Test
    fun `the same place sent again by another phone names that phone`() = runBlocking {
        val deck = anotherDeck()
        deck.send(podcastItem("b"), startAtMs = TWELVE)
        deck.playsTo(FOURTEEN)

        deck.send(podcastItem("b"), startAtMs = TWELVE, from = Requester("you", "Kitchen phone"))

        assertEquals(CarriedOn("b", TWELVE, "Kitchen phone"), deck.state().carriedOn)
    }

    @Test
    fun `a start that is not the phone's place, such as a random one, is not called that`() = runBlocking {
        val deck = anotherDeck()

        deck.send(podcastItem("b"), places = emptyMap(), startAtMs = 30 * MINUTE)

        assertEquals("b" to 30 * MINUTE, lastStart())
        assertNull(deck.state().carriedOn)
    }

    @Test
    fun `an item added to a device with nothing on it begins at its place, and Play next brings its own`() =
        runBlocking {
            val empty = deck()
            empty.send(podcastItem("b"), mode = QueueMode.END)
            assertEquals("b" to TWELVE, lastStart())

            empty.send(podcastItem("c"), places = mapOf("c" to 60_000L), mode = QueueMode.NEXT)
            empty.press(TargetAction.NEXT)

            assertEquals("c" to 60_000L, lastStart())
        }

    @Test
    fun `a row moved to play next keeps the place it has`() = runBlocking {
        val deck = deck()
        deck.send(podcastItem("a"), podcastItem("c"), podcastItem("b"))

        deck.send(podcastItem("b"), places = null, mode = QueueMode.NEXT)
        deck.press(TargetAction.NEXT)

        assertEquals("b" to TWELVE, lastStart())
    }

    @Test
    fun `an older phone that says nothing about places starts later items at 0, as before`() = runBlocking {
        val deck = aThenB()

        deck.send(podcastItem("a"), podcastItem("b"), places = null)
        deck.press(TargetAction.NEXT)

        assertEquals("b" to 0L, lastStart())
        assertEquals(emptyMap<String, Long>(), deck().state().startsAt)
    }

    private fun BackupItem.of(kind: MediaContentKind): BackupItem {
        val playable = checkNotNull(toPlayable())
        return playable.copy(item = playable.item.copy(contentKind = kind)).toBackup()
    }

    @Test
    fun `music, a live item and a looped sound never start at a place, whatever they were sent with`() = runBlocking {
        listOf(MediaContentKind.MUSIC, MediaContentKind.LIVE).forEach { kind ->
            val deck = anotherDeck()
            deck.send(podcastItem("a"), podcastItem("b").of(kind))
            assertEquals("$kind", emptyMap<String, Long>(), deck.state().startsAt)
            deck.press(TargetAction.NEXT)
            assertEquals("$kind", "b" to 0L, lastStart())
            deck.playsTo(FOURTEEN)
            deck.press(TargetAction.PREVIOUS)
            deck.press(TargetAction.NEXT)
            assertEquals("$kind", "b" to 0L, lastStart())
        }
        val looped = deck()
        looped.send(podcastItem("a"), podcastItem("b"), loop = true)
        looped.press(TargetAction.NEXT)
        assertEquals("b" to 0L, lastStart())
    }

    @Test
    fun `a later YouTube video is never reported at a place before the one it started at`() = runBlocking {
        val id = "dQw4w9WgXcQ"
        val deck = deck()
        deck.send(podcastItem("a"), youtubeItem(id), podcastItem("c"), places = mapOf(id to TWELVE))
        deck.press(TargetAction.NEXT)
        assertEquals(id to TWELVE, lastStart())
        player.positionMs = 0
        deck.tick()
        deck.playsTo(TWELVE + MINUTE)
        deck.press(TargetAction.NEXT)

        val told = reported.filter { it.first == id }.map { it.second }
        assertTrue("$told", told.isNotEmpty() && told.all { it >= TWELVE })
    }

    @Test
    fun `the phone hears where the device began the item and when it last went on`() = runBlocking {
        val deck = aThenB()
        deck.press(TargetAction.NEXT)
        val beganAt = now
        deck.playsTo(13 * MINUTE)
        assertEquals(listOf(TWELVE, TWELVE, beganAt), begun("b"))

        deck.press(TargetAction.PAUSE)
        now += 24 * HOUR
        val wentOnAt = now
        deck.press(TargetAction.PLAY)
        deck.playsTo(15 * MINUTE)

        assertEquals(listOf(TWELVE, 13 * MINUTE, wentOnAt), begun("b"))
    }

    @Test
    fun `a device that never goes to the place it was told counts as begun at its start`() = runBlocking {
        val deck = aThenB()
        player.takesPlaces = false
        deck.press(TargetAction.NEXT)
        assertEquals(CarriedOn("b", TWELVE, "My phone"), deck.state().carriedOn)

        now += 2 * MINUTE
        deck.playsTo(2 * MINUTE)

        assertEquals(0L, row("b").beganFromMs)
        assertEquals(2 * MINUTE, row("b").positionMs)
        assertNull("it did not carry on from there", deck.state().carriedOn)
    }

    @Test
    fun `it is said as long as the item plays, and From the start ends it`() = runBlocking {
        val deck = aThenB()
        deck.press(TargetAction.NEXT)
        deck.playsTo(FOURTEEN)
        deck.press(TargetAction.PAUSE)
        deck.press(TargetAction.PLAY)
        deck.control(TargetControl(TargetAction.SEEK, positionMs = 20 * MINUTE))
        assertEquals(CarriedOn("b", TWELVE, "My phone"), deck.state().carriedOn)

        deck.control(TargetControl(TargetAction.SEEK, positionMs = 0))

        assertNull(deck.state().carriedOn)
        assertEquals(0L, player.positionMs)
    }

    @Test
    fun `places neither change the entries' revision nor sit in an entry`() = runBlocking {
        val deck = aThenB()
        val before = deck.state()

        deck.playsTo(FOURTEEN)
        deck.press(TargetAction.NEXT)

        assertEquals(before.revision, deck.state().revision)
        assertEquals(before.entries, deck.state().entries)
    }

    @Test
    fun `a queue of 7000 with 300 half heard says so for those only, and starts one of them there`() = runBlocking {
        val items = (0 until 7_000).map { podcastItem("i$it") }.toTypedArray()
        val halfHeard = (0 until 7_000 step 24).associate { "i$it" to TWELVE + it }
        val deck = deck()

        deck.send(*items, places = halfHeard)
        assertEquals(halfHeard - "i0", deck.state().startsAt)
        deck.tap(24)

        assertEquals("i24" to TWELVE + 24, lastStart())
    }

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val TWELVE = 12 * MINUTE
        const val FOURTEEN = 14 * MINUTE
    }
}
