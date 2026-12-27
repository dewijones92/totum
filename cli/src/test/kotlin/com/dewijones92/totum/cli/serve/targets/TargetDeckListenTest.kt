package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckListenTest {

    private val player = RecordingPlayer()
    private val link = ConnectingLink()
    private val dir = Files.createTempDirectory("deck-listen").toFile()
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private val now = 1_000_000L

    private fun tvDeck(gatedSounds: TargetSounds = sounds, fileName: String = "tv.json") = TargetDeck(
        Target("tv", "Living Room TV", TargetKind.TV),
        player,
        link,
        gatedSounds,
        dir.resolve(fileName),
        clock = { now },
    )

    @Test
    fun `switching a TV target to Listen drops the picture at the current place and Watch brings it back`() =
        runBlocking {
            val tv = tvDeck()
            tv.enqueue(TargetQueueRequest(listOf(youtubeItem("aaaaaaaaaaa")), QueueMode.REPLACE))
            assertTrue(player.requests.last().picture)
            assertFalse(tv.state().sound.audioOnly)

            tv.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(audioOnly = true)))
            assertFalse(player.requests.last().picture)
            assertEquals(1_000L, player.requests.last().startAtMs)
            assertTrue(tv.state().sound.audioOnly)

            tv.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(audioOnly = false)))
            assertTrue(player.requests.last().picture)
            assertEquals(1_000L, player.requests.last().startAtMs)
            assertFalse(tv.state().sound.audioOnly)
        }

    @Test
    fun `toggling Listen during an in-flight skip keeps the new item's start instead of the old item's position`() =
        runBlocking {
            val lookupStarted = CompletableDeferred<Unit>()
            val finishLookup = CompletableDeferred<Unit>()
            val gatedSounds = TargetSounds { item, picture ->
                if (item.item.id.value == "bbbbbbbbbbb" && picture) {
                    lookupStarted.complete(Unit)
                    finishLookup.await()
                }
                "https://sound/${item.item.id.value}"
            }
            val tv = tvDeck(gatedSounds, "tv-inflight-skip.json")
            tv.enqueue(
                TargetQueueRequest(
                    listOf(youtubeItem("aaaaaaaaaaa"), youtubeItem("bbbbbbbbbbb")),
                    QueueMode.REPLACE,
                ),
            )
            player.positionMs = THIRTY_MINUTES_MS

            val skip = launch(Dispatchers.Default) { tv.control(TargetControl(TargetAction.NEXT)) }
            lookupStarted.await()

            tv.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(audioOnly = true)))
            finishLookup.complete(Unit)
            skip.join()

            assertEquals("bbbbbbbbbbb", tv.state().current?.item?.itemId)
            assertEquals(2, player.requests.size)
            assertFalse(player.requests.last().picture)
            assertEquals(0L, player.requests.last().startAtMs)
        }

    @Test
    fun `toggling Listen during an in-flight start from idle keeps the requested start position`() =
        runBlocking {
            val unlocked = CompletableDeferred<Unit>()
            val finishLookup = CompletableDeferred<Unit>()
            val before = Diag.sink
            Diag.sink = Diag.Sink { _, _, message, _ ->
                if ("looking up bbbbbbbbbbb with the deck unlocked" in message) unlocked.complete(Unit)
            }
            try {
                val gatedSounds = TargetSounds { item, picture ->
                    if (item.item.id.value == "bbbbbbbbbbb" && picture) finishLookup.await()
                    "https://sound/${item.item.id.value}"
                }
                val tv = tvDeck(gatedSounds, "tv-inflight-start.json")

                val start = launch(Dispatchers.Default) {
                    tv.enqueue(
                        TargetQueueRequest(
                            listOf(youtubeItem("bbbbbbbbbbb")),
                            QueueMode.REPLACE,
                            startAtMs = EXPLICIT_START_MS,
                        ),
                    )
                }
                unlocked.await()

                tv.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(audioOnly = true)))
                finishLookup.complete(Unit)
                start.join()

                assertEquals("bbbbbbbbbbb", tv.state().current?.item?.itemId)
                assertEquals(1, player.requests.size)
                assertFalse(player.requests.last().picture)
                assertEquals(EXPLICIT_START_MS, player.requests.last().startAtMs)
            } finally {
                Diag.sink = before
            }
        }
}

private const val THIRTY_MINUTES_MS = 1_800_000L
private const val EXPLICIT_START_MS = 42_000L
