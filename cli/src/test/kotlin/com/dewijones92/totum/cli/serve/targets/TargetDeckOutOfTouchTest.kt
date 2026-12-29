package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.DevicePlacesAsk
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** A TV far away that is silent plays on, or its plug was pulled. Nobody knows, so its place is a guess. */
class TargetDeckOutOfTouchTest {

    private val player = RecordingPlayer().apply { durationMs = LENGTH_MS }
    private val dir = Files.createTempDirectory("deck-out-of-touch").toFile()
    private val file = dir.resolve("target-tv.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private val keeper = DevicePlacesKeeper.open(File(dir, "places.jsonl"))
    private val reported = mutableListOf<Long>()
    private val deck = TargetDeck(
        speaker("tv"),
        player,
        ConnectingLink(),
        sounds,
        file,
        reporter = { _, position, _, _ -> reported += position },
        ownerId = { "me" },
        places = keeper,
        scope = scope,
    )

    @After
    fun stop() = scope.cancel()

    private fun savedPlace() = TargetsJson.decodeFromString(TargetState.serializer(), file.readText()).positionMs

    private fun phonesPlace() = keeper.answer(DevicePlacesAsk("me", 0)).places.single().positionMs

    private suspend fun plays(item: BackupItem) {
        deck.enqueue(TargetQueueRequest(listOf(item), QueueMode.REPLACE, from = Requester("me", "My phone")))
        player.positionMs = HEARD_MS
        deck.watch()
        deck.tick()
    }

    private suspend fun isSilentUntil(guessMs: Long) {
        player.outOfTouch = true
        for (guess in HEARD_MS..guessMs step 30_000) {
            player.positionMs = guess
            deck.watch()
            deck.tick()
        }
    }

    @Test
    fun `the guess is shown up to the end of the item, and neither reported nor saved`() = runBlocking {
        plays(youtubeItem("aaaaaaaaaaa"))
        assertEquals(listOf(HEARD_MS), reported.distinct())

        isSilentUntil(HEARD_MS + 60_000)
        assertEquals(HEARD_MS + 60_000, deck.state().positionMs)
        isSilentUntil(LENGTH_MS + 60_000)
        assertEquals("no further than the item is long", LENGTH_MS, deck.state().positionMs)
        deck.saveForShutdown("a test")

        assertEquals(listOf(HEARD_MS), reported.distinct())
        assertEquals(HEARD_MS, savedPlace())
    }

    @Test
    fun `the phone that sent it is not told the guess either`() = runBlocking {
        plays(podcastItem("a"))
        isSilentUntil(LENGTH_MS)
        deck.saveForShutdown("a test")

        assertEquals(HEARD_MS, phonesPlace())
        player.outOfTouch = false
        player.positionMs = HEARD_MS
        deck.lost("not heard from for 5 minutes")
        assertEquals(HEARD_MS, phonesPlace())
    }

    @Test
    fun `lost after minutes of silence, everything has the place where it was last heard`() = runBlocking {
        plays(youtubeItem("aaaaaaaaaaa"))
        isSilentUntil(LENGTH_MS)

        player.outOfTouch = false
        player.positionMs = HEARD_MS
        deck.lost("not heard from for 5 minutes")

        assertEquals(HEARD_MS, deck.state().positionMs)
        assertEquals(listOf(HEARD_MS), reported.distinct())
        assertEquals(HEARD_MS, savedPlace())
    }

    @Test
    fun `another sound during the silence goes on from where it was last heard`() = runBlocking {
        plays(youtubeItem("aaaaaaaaaaa"))
        isSilentUntil(LENGTH_MS)

        deck.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(skipSilence = true)))
        player.outOfTouch = false
        player.positionMs = null
        deck.tick()

        assertEquals(HEARD_MS, player.requests.last().startAtMs)
        assertEquals(2, player.requests.size)
        assertEquals(listOf(HEARD_MS), reported.distinct())
        assertEquals(HEARD_MS, savedPlace())
    }

    @Test
    fun `heard again, its place counts again`() = runBlocking {
        plays(youtubeItem("aaaaaaaaaaa"))
        isSilentUntil(HEARD_MS + 60_000)

        player.outOfTouch = false
        player.positionMs = HEARD_MS + 90_000
        deck.tick()

        assertEquals(listOf(HEARD_MS, HEARD_MS + 90_000), reported.distinct())
        assertEquals(HEARD_MS + 90_000, savedPlace())
    }

    private companion object {
        const val HEARD_MS = 600_000L
        const val LENGTH_MS = 840_000L
    }
}
