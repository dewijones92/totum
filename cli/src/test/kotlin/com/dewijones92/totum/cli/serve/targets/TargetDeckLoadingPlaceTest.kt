package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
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
import com.dewijones92.totum.playback.VolumeBoost
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TargetDeckLoadingPlaceTest {

    private class SlowStartPlayer : TargetPlayer {
        val requests = mutableListOf<PlayRequest>()
        val stepDownsFrom = mutableListOf<Long?>()
        var started = false
        var receiverMs: Long? = 0
        var unstartedMs: Long? = 0

        override fun play(request: PlayRequest) {
            requests += request
            started = false
        }

        fun receiverRunsAt(ms: Long) {
            started = true
            receiverMs = ms
        }

        override fun stepPictureDown(fromMs: Long?): String? {
            stepDownsFrom += fromMs
            return "📉 The picture is now sent at 720p"
        }

        override fun pause(paused: Boolean) = Unit
        override fun seek(positionMs: Long) = Unit
        override fun volume(percent: Int) = Unit
        override val volumePercent: Int? = null
        override fun stop() = Unit
        override val positionMs: Long? get() = if (started) receiverMs else unstartedMs
        override val durationMs: Long? = 5_400_000
        override var onEnded: (failed: Boolean) -> Unit = {}
    }

    private val player = SlowStartPlayer()
    private val dir = Files.createTempDirectory("deck-loading").toFile()
    private val reported = mutableListOf<String>()
    private var now = 1_000_000L
    private val owner = Requester("dewi", "Dewi's phone")

    private fun deck(player: TargetPlayer = this.player, dir: File = this.dir) = TargetDeck(
        Target("lg-tv", "LG TV", TargetKind.TV),
        player,
        ConnectingLink(),
        { item, _ -> "https://sound/${item.item.id.value}" },
        dir.resolve("lg-tv.json"),
        reporter = { entry, position, _, finished -> reported += "${entry.item.itemId}@$position finished=$finished" },
        ownerId = { owner.id },
        clock = { now },
    )

    private fun film(id: String): BackupItem = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("downloads"),
            "Film $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.com/$id.mp4"),
            contentKind = MediaContentKind.STANDARD,
        ),
        PlayHandle.Podcast(),
    ).toBackup()

    private fun youtube(id: String): BackupItem = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("chan"), "Tennis $id", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    ).toBackup()

    private val boostOff = SoundSettings(skipSilence = false, boost = VolumeBoost.OFF)
    private val boostAuto = SoundSettings(skipSilence = false, boost = VolumeBoost.AUTO)

    @Test
    fun `a second sound change before the receiver starts restarts from the asked-for place, not 0`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(film("aaaaaaaaaaa")), QueueMode.REPLACE))
        player.receiverRunsAt(117_997)

        deck.control(TargetControl(TargetAction.SOUND, sound = boostAuto))
        deck.control(TargetControl(TargetAction.SOUND, sound = boostOff))

        assertEquals(listOf(0L, 117_997L, 117_997L), player.requests.map { it.startAtMs })
    }

    @Test
    fun `while the receiver has not started the deck reports the asked-for place, and the receiver's once it moves`() =
        runBlocking {
            val deck = deck()
            deck.enqueue(TargetQueueRequest(listOf(film("aaaaaaaaaaa")), QueueMode.REPLACE))
            player.receiverRunsAt(117_997)
            deck.control(TargetControl(TargetAction.SOUND, sound = boostAuto))

            assertEquals("not started: the asked-for place", 117_997L, deck.state().positionMs)

            player.receiverRunsAt(118_400)
            assertEquals("started: the receiver's own", 118_400L, deck.state().positionMs)

            player.receiverRunsAt(120_000)
            assertEquals(120_000L, deck.state().positionMs)
        }

    @Test
    fun `a receiver that cannot say where it is also leaves the asked-for place`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(film("aaaaaaaaaaa")), QueueMode.REPLACE))
        player.receiverRunsAt(117_997)
        deck.control(TargetControl(TargetAction.SOUND, sound = boostAuto))
        player.unstartedMs = null

        deck.control(TargetControl(TargetAction.SOUND, sound = boostOff))

        assertEquals(117_997L, player.requests.last().startAtMs)
    }

    @Test
    fun `a progress report while the receiver has not started sends the asked-for place, never 0`() = runBlocking {
        val deck = deck()
        deck.enqueue(
            TargetQueueRequest(listOf(youtube("aaaaaaaaaaa")), QueueMode.REPLACE, from = owner),
        )
        player.receiverRunsAt(117_997)
        deck.control(TargetControl(TargetAction.SOUND, sound = boostAuto))
        reported.clear()

        deck.tick()
        deck.control(TargetControl(TargetAction.PAUSE))

        assertEquals(listOf("aaaaaaaaaaa@117997 finished=false", "aaaaaaaaaaa@117997 finished=false"), reported)
    }

    @Test
    fun `a tick while the receiver has not started saves the asked-for place, so a restart does not lose it`() =
        runBlocking {
            val deck = deck()
            deck.enqueue(TargetQueueRequest(listOf(film("aaaaaaaaaaa")), QueueMode.REPLACE))
            player.receiverRunsAt(117_997)
            deck.control(TargetControl(TargetAction.SOUND, sound = boostAuto))

            deck.tick()
            player.unstartedMs = null

            assertEquals(117_997L, deck().state().positionMs)
        }

    @Test
    fun `a seek while it loads becomes the asked-for place`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(film("aaaaaaaaaaa")), QueueMode.REPLACE))
        player.receiverRunsAt(117_997)
        deck.control(TargetControl(TargetAction.SOUND, sound = boostAuto))

        deck.control(TargetControl(TargetAction.SEEK, positionMs = 50_000))

        assertEquals(50_000L, deck.state().positionMs)
    }

    private class Seeking(val placeAfterSeeks: Long?, val placeAtTheEnd: Long?)

    private fun seeksWhileLoading(seeks: List<Long>, refused: Long?): Seeking = runBlocking {
        val player = SlowStartPlayer().apply { unstartedMs = null }
        val deck = deck(player, Files.createTempDirectory("deck-loading-seeks").toFile())
        deck.enqueue(TargetQueueRequest(listOf(film("aaaaaaaaaaa")), QueueMode.REPLACE))
        seeks.forEach { deck.control(TargetControl(TargetAction.SEEK, positionMs = it)) }
        val placeAfterSeeks = deck.state().positionMs
        refused?.let { deck.seekRefused(it, "Failed to execute seek ${it / 1_000.0}.") }
        player.receiverRunsAt(15_779)
        Seeking(placeAfterSeeks, deck.state().positionMs)
    }

    @Test
    fun `a seek while it loads that the receiver did not take is not kept as the place`() {
        val kept = seeksWhileLoading(listOf(1_020_285L), refused = null)
        val refused = seeksWhileLoading(listOf(1_020_285L), refused = 1_020_285L)

        assertEquals("the load holds the asked-for place", 1_020_285L, refused.placeAfterSeeks)
        assertEquals("control: without the refusal the hold keeps the seek", 1_020_285L, kept.placeAtTheEnd)
        assertEquals("the TV plays from the start, and the deck says so", 15_779L, refused.placeAtTheEnd)
    }

    @Test
    fun `a refusal of an older seek leaves the newer one's place`() {
        val seeks = listOf(1_020_285L, 1_061_450L)
        val untouched = seeksWhileLoading(seeks, refused = null)
        val refused = seeksWhileLoading(seeks, refused = 1_020_285L)

        assertEquals("the refusal of the older seek changes nothing", untouched.placeAtTheEnd, refused.placeAtTheEnd)
        assertEquals("still loading towards the newer seek", 1_061_450L, refused.placeAtTheEnd)
    }

    private fun lateRefusalAfter(reload: Boolean): Long? = runBlocking {
        val player = SlowStartPlayer().apply { unstartedMs = null }
        val deck = deck(player, Files.createTempDirectory("deck-loading-reload").toFile())
        deck.enqueue(TargetQueueRequest(listOf(film("aaaaaaaaaaa")), QueueMode.REPLACE))
        deck.control(TargetControl(TargetAction.SEEK, positionMs = 1_020_285))
        if (reload) {
            deck.enqueue(TargetQueueRequest(listOf(film("aaaaaaaaaaa")), QueueMode.REPLACE, startAtMs = 300_000))
        }
        deck.seekRefused(1_020_285, "Failed to execute seek 1020.285.")
        player.receiverRunsAt(15_779)
        deck.state().positionMs
    }

    @Test
    fun `a late refusal of a seek asked before a reload leaves the new load's place`() {
        val notReloaded = lateRefusalAfter(reload = false)
        val reloaded = lateRefusalAfter(reload = true)

        assertEquals("control: with no reload the refusal lets the receiver's place stand", 15_779L, notReloaded)
        assertEquals("the reload's place holds until the receiver reaches it", 300_000L, reloaded)
    }

    private fun refusalAfterAnAdd(mode: QueueMode?): Long? = runBlocking {
        val player = SlowStartPlayer().apply { unstartedMs = null }
        val deck = deck(player, Files.createTempDirectory("deck-loading-add").toFile())
        deck.enqueue(TargetQueueRequest(listOf(film("aaaaaaaaaaa")), QueueMode.REPLACE))
        deck.control(TargetControl(TargetAction.SEEK, positionMs = 1_020_285))
        mode?.let { deck.enqueue(TargetQueueRequest(listOf(film("bbbbbbbbbbb")), it)) }
        deck.seekRefused(1_020_285, "Failed to execute seek 1020.285.")
        player.receiverRunsAt(15_779)
        deck.state().positionMs
    }

    @Test
    fun `an item added while one loads leaves a refusal of the seek asked during the load free to move the place`() {
        val nothingAdded = refusalAfterAnAdd(mode = null)
        val addedAtTheEnd = refusalAfterAnAdd(mode = QueueMode.END)
        val addedNext = refusalAfterAnAdd(mode = QueueMode.NEXT)

        assertEquals("control: with nothing added the refusal lets the receiver's place stand", 15_779L, nothingAdded)
        assertEquals("an add at the end starts nothing, so the refusal still counts", 15_779L, addedAtTheEnd)
        assertEquals("a play-next starts nothing either", 15_779L, addedNext)
    }

    @Test
    fun `a receiver that plays from the beginning does not write its place over the kept one`() = runBlocking {
        val deck = deck()
        val video = youtube("aaaaaaaaaaa")
        deck.enqueue(TargetQueueRequest(listOf(video), QueueMode.REPLACE, from = owner, startAtMs = 300_000))
        reported.clear()

        repeat(60) { second ->
            now += 1_000
            player.receiverRunsAt(second * 1_000L)
            deck.tick()
        }
        assertEquals("where the receiver says it is", 59_000L, player.positionMs)
        deck.control(TargetControl(TargetAction.PAUSE))

        assertEquals(setOf("aaaaaaaaaaa@300000 finished=false"), reported.toSet())
        val afterARestart = deck(SlowStartPlayer().apply { unstartedMs = null })
        assertEquals("also after a restart of the Pi", 300_000L, afterARestart.state().positionMs)
    }

    @Test
    fun `a receiver that never starts is believed again after two minutes of playing`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(film("aaaaaaaaaaa")), QueueMode.REPLACE))
        player.receiverRunsAt(117_997)
        deck.control(TargetControl(TargetAction.SOUND, sound = boostAuto))
        assertEquals(117_997L, deck.state().positionMs)

        now += 121_000

        assertEquals("the hold is over, so the receiver's own word stands", 0L, deck.state().positionMs)
    }

    @Test
    fun `a start that begins at a place keeps it until the receiver reaches it`() = runBlocking {
        val deck = deck()
        deck.enqueue(
            TargetQueueRequest(listOf(film("aaaaaaaaaaa")), QueueMode.REPLACE, startAtMs = 600_000),
        )
        assertEquals(600_000L, player.requests.single().startAtMs)

        assertEquals(600_000L, deck.state().positionMs)
        player.receiverRunsAt(600_300)
        assertEquals(600_300L, deck.state().positionMs)
    }

    @Test
    fun `a picture that steps down while the load is still going restarts from the asked-for place`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(youtube("aaaaaaaaaaa")), QueueMode.REPLACE, startAtMs = 117_997))
        deck.watch()
        now += 10_000
        deck.watch()

        assertEquals(listOf<Long?>(117_997L), player.stepDownsFrom)
        assertTrue(player.requests.isNotEmpty())
    }
}
