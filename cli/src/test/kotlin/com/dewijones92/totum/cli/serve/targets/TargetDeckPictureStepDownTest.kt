package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckPictureStepDownTest {

    private class Player : TargetPlayer {
        var position: Long? = 1_000
        var steps = 0
        var stepNote: String? = "📉 The picture is now sent at 1080p30"
        var requests = 0
        override fun stepPictureDown(fromMs: Long?): String? {
            steps++
            return stepNote
        }
        override fun play(request: PlayRequest) {
            requests++
        }
        override fun pause(paused: Boolean) = Unit
        override fun seek(positionMs: Long) = Unit
        override fun volume(percent: Int) = Unit
        override val volumePercent: Int? = null
        override fun stop() = Unit
        override val positionMs: Long? get() = position
        override val durationMs: Long? = 600_000
        override var onEnded: (failed: Boolean) -> Unit = {}
    }

    private class Sounds : TargetSounds {
        override suspend fun urlFor(item: PlayableItem, picture: Boolean): String? = "https://x/${item.item.id.value}"
    }

    private val player = Player()
    private val file = Files.createTempDirectory("deck-step").toFile().resolve("tv.json")
    private var now = 1_000_000L

    private fun deck(kind: TargetKind = TargetKind.TV) = TargetDeck(
        Target("tv", "Lounge TV", kind),
        player,
        ConnectingLink(),
        Sounds(),
        file,
        clock = { now },
    )

    private fun video(id: String): BackupItem = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("yt"),
            "Tennis $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
            contentKind = MediaContentKind.STANDARD,
        ),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    ).toBackup()

    private fun podcast(id: String): BackupItem = podcastItem(id)

    @Test
    fun `a picture that has not moved for ten seconds while playing steps the picture down once`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(video("aaaaaaaaaaa")), QueueMode.REPLACE))
        deck.watch()
        now += 8_000
        deck.watch()
        assertEquals("eight seconds is not enough", 0, player.steps)

        now += 2_000
        deck.watch()

        assertEquals(1, player.steps)
    }

    @Test
    fun `after a step the reload is a load, so a second step waits for the start timeout`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(video("aaaaaaaaaaa")), QueueMode.REPLACE))
        deck.watch()
        now += 10_000
        deck.watch()
        assertEquals(1, player.steps)

        now += 2_000
        deck.watch()
        now += 8_000
        deck.watch()
        assertEquals("the reload is still loading, not stalled", 1, player.steps)

        now += 40_000
        deck.watch()
        assertEquals(2, player.steps)
    }

    @Test
    fun `a position that keeps moving never steps down`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(video("aaaaaaaaaaa")), QueueMode.REPLACE))
        repeat(20) {
            now += 5_000
            player.position = (player.position ?: 0) + 5_000
            deck.watch()
        }

        assertEquals(0, player.steps)
    }

    @Test
    fun `a sound only item never asks for a lower picture`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(podcast("a")), QueueMode.REPLACE))
        deck.watch()
        now += 30_000
        deck.watch()

        assertEquals(0, player.steps)
    }

    @Test
    fun `a reload that has not moved off its start place in 12 seconds is a load, not a stall`() = runBlocking {
        player.position = 129_162
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(video("aaaaaaaaaaa")), QueueMode.REPLACE, startAtMs = 129_162))
        deck.watch()
        repeat(6) {
            now += 2_000
            deck.watch()
        }

        assertEquals("twelve seconds on the start place is a slow load", 0, player.steps)
    }

    @Test
    fun `a load that never moves off its start place steps down once the start timeout is over`() = runBlocking {
        player.position = 129_162
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(video("aaaaaaaaaaa")), QueueMode.REPLACE, startAtMs = 129_162))
        deck.watch()
        now += 40_000
        deck.watch()
        assertEquals("still inside the 45 s start timeout", 0, player.steps)

        now += 6_000
        deck.watch()

        assertEquals(1, player.steps)
    }

    @Test
    fun `a slow reload after a sound change is not stepped down while it loads`() = runBlocking {
        player.position = 129_162
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(video("aaaaaaaaaaa")), QueueMode.REPLACE, startAtMs = 129_162))
        deck.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(skipSilence = true)))
        deck.watch()
        repeat(6) {
            now += 2_000
            deck.watch()
        }

        assertEquals(2, player.requests)
        assertEquals(0, player.steps)
    }

    @Test
    fun `a load that moves after twelve seconds is never stepped down, however long it then plays`() = runBlocking {
        player.position = 129_162
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(video("aaaaaaaaaaa")), QueueMode.REPLACE, startAtMs = 129_162))
        deck.watch()
        repeat(6) {
            now += 2_000
            deck.watch()
        }
        repeat(20) {
            now += 5_000
            player.position = (player.position ?: 0) + 5_000
            deck.watch()
        }

        assertEquals(0, player.steps)
    }

    @Test
    fun `when there is nothing lower it asks once and then stays quiet until the position moves`() = runBlocking {
        player.stepNote = null
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(video("aaaaaaaaaaa")), QueueMode.REPLACE))
        deck.watch()
        now += 10_000
        deck.watch()
        now += 30_000
        deck.watch()

        assertEquals(1, player.steps)
        assertTrue(deck.state().playing)
    }
}
