package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAsk
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TargetDeckPlacesForThePhoneTest {

    private val player = RecordingPlayer().apply { durationMs = 3_600_000 }
    private val dir = Files.createTempDirectory("deck-places").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private val keeper = DevicePlacesKeeper.open(File(dir, "places.jsonl"))
    private val me = Requester("me", "My phone")

    @After
    fun stop() = scope.cancel()

    private fun deck(target: Target = speaker(), owner: String? = null) = TargetDeck(
        target,
        player,
        ConnectingLink(),
        sounds,
        dir.resolve("target-${target.id}.json"),
        ownerId = { owner },
        places = keeper,
        scope = scope,
    )

    private suspend fun TargetDeck.send(
        vararg items: BackupItem,
        from: Requester? = me,
        mode: QueueMode = QueueMode.REPLACE,
        loop: Boolean = false,
    ) = enqueue(TargetQueueRequest(items.toList(), mode, from = from, loop = loop))

    private suspend fun TargetDeck.playsTo(ms: Long) {
        player.positionMs = ms
        watch()
    }

    private suspend fun TargetDeck.press(action: TargetAction) = control(TargetControl(action))

    private fun held(phone: String = "me"): List<DevicePlace> = keeper.answer(DevicePlacesAsk(phone, 0)).places

    private fun places(phone: String = "me") = held(phone).map { it.itemId to it.positionMs }

    @Test
    fun `a pause, a skip and every look while it plays say where the item is`() = runBlocking {
        val deck = deck()
        deck.send(podcastItem("a"), podcastItem("b"))
        deck.playsTo(600_000)
        deck.tick()
        assertEquals(listOf("a" to 600_000L), places())

        deck.playsTo(700_000)
        deck.press(TargetAction.PAUSE)
        assertEquals(listOf("a" to 700_000L), places())

        deck.press(TargetAction.PLAY)
        deck.playsTo(800_000)
        deck.press(TargetAction.NEXT)
        assertEquals(listOf("a" to 800_000L), places())
        assertFalse(held().single().finished)
    }

    @Test
    fun `another queue sent to it leaves the place of the item it interrupts`() = runBlocking {
        val deck = deck()
        deck.send(podcastItem("a"))
        deck.playsTo(600_000)

        deck.send(podcastItem("b"), from = Requester("you", "Your phone"))

        assertEquals(listOf("a" to 600_000L), places())
    }

    @Test
    fun `an item heard to its end on a speaker is finished`() = runBlocking {
        val deck = deck()
        deck.send(podcastItem("a"))
        deck.playsTo(3_550_000)

        deck.ended(failed = false)

        assertTrue(held().single().finished)
    }

    @Test
    fun `a TV that says finished at 40 of 60 minutes is not believed, and at the end it is`() = runBlocking {
        val deck = deck(Target("tv", "TV", TargetKind.TV))
        deck.send(podcastItem("a"), podcastItem("b"))
        deck.playsTo(2_400_000)
        deck.ended(failed = false)
        assertEquals(listOf("a" to 2_400_000L), places())
        assertFalse(held().single().finished)

        deck.playsTo(3_595_000)
        deck.ended(failed = false)

        assertTrue(held().single { it.itemId == "b" }.finished)
    }

    @Test
    fun `a sound that breaks off leaves its place, and one that never began does not`() = runBlocking {
        val deck = deck()
        deck.send(podcastItem("a"), podcastItem("b"))
        deck.playsTo(2_400_000)
        player.positionMs = null
        deck.ended(failed = true)
        assertEquals(listOf("a" to 2_400_000L), places())

        deck.ended(failed = true)

        assertEquals(listOf("a" to 2_400_000L), places())
    }

    @Test
    fun `a lost connection leaves its place`() = runBlocking {
        val deck = deck()
        deck.send(podcastItem("a"))
        deck.playsTo(2_400_000)

        deck.lost("gone")

        assertEquals(listOf("a" to 2_400_000L), places())
    }

    private fun BackupItem.changed(kind: MediaContentKind? = null, id: String? = null): BackupItem {
        val playable = checkNotNull(toPlayable())
        val item = playable.item
        return playable.copy(
            item = item.copy(id = id?.let(::MediaItemId) ?: item.id, contentKind = kind ?: item.contentKind),
        ).toBackup()
    }

    @Test
    fun `music, a live item, a Jellyfin item, a looped sound and a video YouTube is told about do not take part`() =
        runBlocking {
            val deck = deck(owner = "me")
            val left = mapOf(
                "music" to podcastItem("m").changed(kind = MediaContentKind.MUSIC),
                "live" to podcastItem("l").changed(kind = MediaContentKind.LIVE),
                "jellyfin" to podcastItem("j").changed(id = "jellyfin:1"),
                "youtube" to youtubeItem("dQw4w9WgXcQ"),
            )
            left.values.forEach { item ->
                deck.send(item)
                deck.playsTo(2_400_000)
                deck.press(TargetAction.PAUSE)
            }
            deck.send(podcastItem("loop"), loop = true)
            deck.playsTo(2_400_000)
            deck.press(TargetAction.PAUSE)

            assertEquals(emptyList<Pair<String, Long>>(), places())
        }

    @Test
    fun `a video from a phone that YouTube is not told about takes part`() = runBlocking {
        val deck = deck(owner = "somebody else")
        deck.send(youtubeItem("dQw4w9WgXcQ"))
        deck.playsTo(2_400_000)
        deck.press(TargetAction.PAUSE)

        assertEquals(listOf("dQw4w9WgXcQ" to 2_400_000L), places())
    }

    @Test
    fun `the last phone that sent the item owns its place`() = runBlocking {
        val deck = deck()
        deck.send(podcastItem("a"))
        deck.playsTo(600_000)
        deck.press(TargetAction.PAUSE)
        deck.send(podcastItem("a"), from = Requester("you", "Your phone"))
        deck.playsTo(900_000)
        deck.press(TargetAction.PAUSE)

        assertEquals(listOf("a" to 600_000L), places("me"))
        assertEquals(listOf("a" to 900_000L), places("you"))
    }

    @Test
    fun `a restart knows whose item it is, and an older saved queue moves nobody's place`() = runBlocking {
        deck().run {
            send(podcastItem("a"))
            press(TargetAction.PAUSE)
        }
        val file = dir.resolve("target-bar.json")
        assertTrue(file.readText().contains("\"phones\""))

        val again = deck()
        again.press(TargetAction.PLAY)
        again.playsTo(1_200_000)
        again.press(TargetAction.PAUSE)
        assertEquals(listOf("a" to 1_200_000L), places())

        DeckStore(file).run { save(checkNotNull(restore("bar")), "bar") }
        val old = deck()
        old.press(TargetAction.PLAY)
        old.playsTo(1_800_000)
        old.press(TargetAction.PAUSE)
        assertEquals(listOf("a" to 1_200_000L), places())
    }

    @Test
    fun `the phone's id is not in what a phone is told of the deck`() = runBlocking {
        val deck = deck()
        deck.send(podcastItem("a"), from = Requester("a-secret-id", "My phone"))

        assertFalse(deck.state().toString().contains("a-secret-id"))
    }
}
