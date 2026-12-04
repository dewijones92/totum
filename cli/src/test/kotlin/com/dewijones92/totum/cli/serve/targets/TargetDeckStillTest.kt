package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.StillPictures
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.domain.PhoneMediaEntry
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.domain.toStillOrNull
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckStillTest {

    private class Sounds : TargetSounds {
        override suspend fun urlFor(item: PlayableItem, picture: Boolean): String? =
            ((item.handle as? PlayHandle.Podcast)?.audioUrl ?: item.item.mediaUrl)?.value
    }

    private val player = RecordingPlayer()
    private val file = Files.createTempDirectory("deck-still").toFile().resolve("deck.json")
    private var now = 1_000_000L

    private fun deck(kind: TargetKind) = TargetDeck(
        Target("t", "Lounge", kind),
        player,
        ConnectingLink(),
        Sounds(),
        file,
        clock = { now },
    )

    private fun entry(kind: PhoneMediaKind, ref: String) = PhoneMediaEntry(
        kind = kind,
        key = PhoneMediaIds.keyOf(ref, "/storage/emulated/0/DCIM/$ref"),
        title = "Photo $ref",
        path = "/storage/emulated/0/DCIM/$ref",
        uri = "content://media/external/images/media/$ref",
    )

    private fun photo(ref: String): BackupItem {
        val still = checkNotNull(entry(PhoneMediaKind.PHOTO, ref).toStillOrNull("/cache/$ref.jpg"))
        val sent = PlayHandle.Podcast(
            localPath = "/cache/$ref.jpg",
            audioUrl = HttpUrl.of("http://192.168.1.20:8890/p/tok$ref/media.jpg")
        )
        return PlayableItem(still.item.copy(mediaUrl = sent.audioUrl), sent).toBackup()
    }

    private fun clip(ref: String): BackupItem {
        val playable = checkNotNull(entry(PhoneMediaKind.VIDEO, ref).toPlayableOrNull())
        val sent = PlayHandle.Podcast(
            localPath = "/clips/$ref.mp4",
            audioUrl = HttpUrl.of("http://192.168.1.20:8890/p/tok$ref/media.mp4")
        )
        return PlayableItem(playable.item.copy(mediaUrl = sent.audioUrl), sent).toBackup()
    }

    @Test
    fun `a speaker refuses a photo with the reason and plays nothing`() = runBlocking {
        val deck = deck(TargetKind.SPEAKER)

        val result = deck.enqueue(TargetQueueRequest(listOf(photo("1")), QueueMode.REPLACE))

        assertTrue(result.toString(), result is EnqueueResult.Refused)
        assertTrue(
            (result as EnqueueResult.Refused).why.contains(StillPictures.NEEDS_A_SCREEN),
        )
        assertTrue(player.requests.isEmpty())
    }

    @Test
    fun `a speaker given a photo among songs plays the songs and leaves the photo out`() = runBlocking {
        val deck = deck(TargetKind.SPEAKER)

        deck.enqueue(TargetQueueRequest(listOf(photo("1"), podcastItem("a")), QueueMode.REPLACE))

        assertEquals(listOf("a"), player.requests.map { it.itemId })
    }

    @Test
    fun `a screen plays a photo as a still from its keyed address`() = runBlocking {
        val deck = deck(TargetKind.TV)

        deck.enqueue(TargetQueueRequest(listOf(photo("1")), QueueMode.REPLACE))

        val request = player.requests.single()
        assertTrue(request.still)
        assertTrue(request.picture)
        assertEquals("http://192.168.1.20:8890/p/tok1/media.jpg", request.url)
    }

    @Test
    fun `a clip is not a still, so it is watched and loaded as a video`() = runBlocking {
        val deck = deck(TargetKind.TV)

        deck.enqueue(TargetQueueRequest(listOf(clip("2")), QueueMode.REPLACE))

        val request = player.requests.single()
        assertEquals(false, request.still)
        assertTrue(request.picture)
    }

    @Test
    fun `a photo is not called stalled however long it stays up`() = runBlocking {
        val deck = deck(TargetKind.TV)
        deck.enqueue(TargetQueueRequest(listOf(photo("1")), QueueMode.REPLACE))
        player.positionMs = null

        deck.watch()
        now += 120_000
        deck.watch()

        assertNull(deck.state().problem)
        assertEquals(1, player.requests.size)
    }

    @Test
    fun `with another item queued a photo gives way after its dwell`() = runBlocking {
        val deck = deck(TargetKind.TV)
        deck.enqueue(TargetQueueRequest(listOf(photo("1"), photo("2")), QueueMode.REPLACE))
        deck.watch()
        now += StillPictures.DWELL_MS - 1
        deck.watch()
        assertEquals("not before its dwell", 1, player.requests.size)

        now += 1
        deck.watch()

        assertEquals(
            listOf(
                "1",
                "2"
            ).map {
                PhoneMediaIds.id(
                    PhoneMediaKind.PHOTO,
                    PhoneMediaIds.keyOf(it, "/storage/emulated/0/DCIM/$it")
                ).value
            },
            player.requests.map { it.itemId }
        )
    }

    @Test
    fun `the last photo stays up until it is stopped`() = runBlocking {
        val deck = deck(TargetKind.TV)
        deck.enqueue(TargetQueueRequest(listOf(photo("1")), QueueMode.REPLACE))

        repeat(6) {
            now += StillPictures.DWELL_MS
            deck.watch()
        }

        assertEquals(1, player.requests.size)
        assertTrue(deck.state().playing)
        assertNull(deck.state().problem)
    }
}
