package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.sponsorblock.SegmentLookup
import com.dewijones92.totum.data.sponsorblock.SponsorBlockSegmentSource
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetSegment
import com.dewijones92.totum.data.targets.TargetSkipped
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import kotlin.time.Duration.Companion.milliseconds

class TargetDeckSkipsTest {

    private class Receiver : TargetPlayer {
        val seeks = mutableListOf<Long>()
        val played = mutableListOf<String?>()
        var slowToLoad = false
        override var positionMs: Long? = 0
        override var durationMs: Long? = LENGTH_MS

        override fun play(request: PlayRequest) {
            played += request.itemId
            positionMs = if (slowToLoad) 0 else request.startAtMs
        }

        override fun seek(positionMs: Long) {
            seeks += positionMs
        }

        override fun pause(paused: Boolean) = Unit
        override fun volume(percent: Int) = Unit
        override val volumePercent: Int? = null
        override fun stop() = Unit
        override var onEnded: (failed: Boolean) -> Unit = {}
    }

    private class Segments(private val found: List<SkipSegment>) : TargetSounds {
        val asked = mutableListOf<Set<SkipCategory>>()

        override suspend fun urlFor(item: PlayableItem, picture: Boolean) = "https://sound/${item.item.id.value}"

        override suspend fun segmentsFor(item: PlayableItem, categories: Set<SkipCategory>): SegmentLookup {
            asked += categories
            return SegmentLookup.Answered(found)
        }
    }

    private val receiver = Receiver()
    private val sponsor = segment(100_000, 160_000)
    private val sounds = Segments(listOf(sponsor))
    private val dir = Files.createTempDirectory("deck-skips").toFile()
    private var now = 1_000_000L

    private fun deck(sounds: TargetSounds = this.sounds) = TargetDeck(
        Target("lg-tv", "LG TV", TargetKind.TV),
        receiver,
        ConnectingLink(),
        sounds,
        dir.resolve("lg-tv.json"),
        clock = { now },
        scope = CoroutineScope(Dispatchers.Unconfined),
    )

    private fun segment(fromMs: Long, toMs: Long) =
        SkipSegment(fromMs.milliseconds, toMs.milliseconds, SkipCategory.SPONSOR)

    private suspend fun TargetDeck.play(vararg items: BackupItem, categories: List<String>? = null) =
        enqueue(TargetQueueRequest(items.toList(), QueueMode.REPLACE, skipCategories = categories))

    private suspend fun TargetDeck.at(ms: Long) {
        now += TICK_MS
        receiver.positionMs = ms
        lookForASkip()
    }

    @Test
    fun `a deck whose position enters a segment seeks once, to its end`() = runBlocking {
        val deck = deck()
        deck.play(youtubeItem("aaaaaaaaaaa"))

        deck.at(99_000)
        assertEquals("before the segment", emptyList<Long>(), receiver.seeks)
        deck.at(100_400)
        deck.at(160_100)
        deck.at(161_000)

        assertEquals(listOf(160_000L), receiver.seeks)
    }

    @Test
    fun `a receiver slow to seek still says the old place, and is not asked again`() = runBlocking {
        val deck = deck()
        deck.play(youtubeItem("aaaaaaaaaaa"))

        deck.at(100_400)
        repeat(60) { deck.at(101_000L + it * TICK_MS) }

        assertEquals(listOf(160_000L), receiver.seeks)
    }

    @Test
    fun `a receiver that lands just before the end of the segment is not asked again`() = runBlocking {
        val deck = deck()
        deck.play(youtubeItem("aaaaaaaaaaa"))

        deck.at(100_400)
        deck.at(158_500)
        deck.at(159_000)

        assertEquals(listOf(160_000L), receiver.seeks)
    }

    @Test
    fun `seeking back into a segment skips it again, as the phone does`() = runBlocking {
        val deck = deck()
        deck.play(youtubeItem("aaaaaaaaaaa"))
        deck.at(100_400)
        deck.at(165_000)

        deck.control(TargetControl(TargetAction.SEEK, positionMs = 120_000))
        deck.at(120_300)

        assertEquals(listOf(160_000L, 120_000L, 160_000L), receiver.seeks)
    }

    @Test
    fun `a seek away while the receiver still says a place inside the segment is left alone`() = runBlocking {
        val deck = deck()
        deck.play(youtubeItem("aaaaaaaaaaa"))
        deck.at(100_400)

        deck.control(TargetControl(TargetAction.SEEK, positionMs = 20_000))
        deck.at(101_500)
        deck.at(20_400)

        assertEquals(listOf(160_000L, 20_000L), receiver.seeks)
    }

    @Test
    fun `nothing is skipped until the item has loaded at the place it was asked for`() = runBlocking {
        val deck = deck()
        receiver.slowToLoad = true
        deck.enqueue(
            TargetQueueRequest(listOf(youtubeItem("aaaaaaaaaaa")), QueueMode.REPLACE, startAtMs = 300_000),
        )

        deck.at(120_000)
        deck.at(300_500)

        assertEquals(emptyList<Long>(), receiver.seeks)
    }

    @Test
    fun `a paused deck and a live item skip nothing`() = runBlocking {
        val deck = deck()
        deck.play(youtubeItem("aaaaaaaaaaa"))
        deck.control(TargetControl(TargetAction.PAUSE))
        deck.at(120_000)

        deck.play(live("bbbbbbbbbbb"))
        deck.at(120_000)

        assertEquals(emptyList<Long>(), receiver.seeks)
        assertEquals("a live item is not looked up", 1, sounds.asked.size)
    }

    @Test
    fun `a segment that runs to the end of the item moves on to the next one`() = runBlocking {
        val deck = deck(Segments(listOf(segment(500_000, LENGTH_MS + 8))))
        deck.play(youtubeItem("aaaaaaaaaaa"), youtubeItem("bbbbbbbbbbb"))

        deck.at(500_300)

        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), receiver.played)
        assertEquals(emptyList<Long>(), receiver.seeks)
    }

    @Test
    fun `a speaker whose cut sound is shorter than the item still skips to the segment's own end`() = runBlocking {
        val deck = deck()
        deck.play(youtubeItem("aaaaaaaaaaa").copy(durationMs = LENGTH_MS))
        receiver.durationMs = 130_000

        deck.at(100_400)

        assertEquals(listOf(160_000L), receiver.seeks)
        assertEquals(listOf<String?>("aaaaaaaaaaa"), receiver.played)
    }

    @Test
    fun `the phone's categories are used and kept over a restart, and an older phone gets the default`() = runBlocking {
        deck().play(youtubeItem("aaaaaaaaaaa"))
        deck().play(youtubeItem("aaaaaaaaaaa"), categories = listOf("filler"))
        deck().control(TargetControl(TargetAction.PLAY))

        assertEquals(
            listOf(
                SponsorBlockSegmentSource.DEFAULT_CATEGORIES,
                setOf(SkipCategory.FILLER),
                setOf(SkipCategory.FILLER),
            ),
            sounds.asked,
        )
    }

    @Test
    fun `with every category off nothing is asked`() = runBlocking {
        deck().play(youtubeItem("aaaaaaaaaaa"), categories = emptyList())

        assertTrue(sounds.asked.isEmpty())
    }

    @Test
    fun `the state tells the phone which segments there are and what was skipped`() = runBlocking {
        val deck = deck()
        deck.play(youtubeItem("aaaaaaaaaaa"))
        assertEquals(listOf(TargetSegment(100_000, 160_000, "sponsor")), deck.state().skips?.segments)
        assertNull(deck.state().skips?.last)

        deck.at(100_400)

        assertEquals(TargetSkipped(100_400, 160_000, 1, "sponsor"), deck.state().skips?.last)
    }

    private suspend fun TargetDeck.edit(edit: QueueEdit) = control(TargetControl(TargetAction.EDIT, edit = edit))

    private suspend fun TargetDeck.undo(revision: Long) =
        control(TargetControl(TargetAction.UNDO, revision = revision))

    @Test
    fun `an edit around the playing item, a skip and then the undo each leave the others alone`() = runBlocking {
        val deck = deck()
        deck.play(youtubeItem("aaaaaaaaaaa"), youtubeItem("bbbbbbbbbbb"))

        val edited = deck.edit(QueueEdit.Move("bbbbbbbbbbb", "aaaaaaaaaaa", after = false))
        deck.at(100_400)
        val undone = deck.undo(edited.revision)
        deck.at(161_000)

        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), undone.entries.map { it.item.itemId })
        assertEquals(TargetSkipped(100_400, 160_000, 1, "sponsor"), undone.skips?.last)
        assertEquals(listOf(160_000L), receiver.seeks)
        assertEquals("the segments are not looked up again", 1, sounds.asked.size)
    }

    @Test
    fun `removing the playing item skips in the one that follows, and an undo does not stop that`() = runBlocking {
        val deck = deck()
        deck.play(youtubeItem("aaaaaaaaaaa"), youtubeItem("bbbbbbbbbbb"))
        deck.at(100_400)

        val edited = deck.edit(QueueEdit.Remove(listOf("aaaaaaaaaaa")))
        assertNull("nothing is skipped yet in the next item", edited.skips?.last)
        deck.undo(edited.revision)
        deck.at(100_400)

        assertEquals(listOf<String?>("aaaaaaaaaaa", "bbbbbbbbbbb"), receiver.played)
        assertEquals("bbbbbbbbbbb", deck.state().current?.item?.itemId)
        assertEquals(listOf(160_000L, 160_000L), receiver.seeks)
    }

    @Test
    fun `a cleared queue skips nothing, and skips again once it is put back and played`() = runBlocking {
        val deck = deck()
        deck.play(youtubeItem("aaaaaaaaaaa"))

        val cleared = deck.edit(QueueEdit.Clear)
        deck.at(100_400)
        assertEquals(emptyList<Long>(), receiver.seeks)
        assertNull(cleared.skips)

        deck.undo(cleared.revision)
        deck.control(TargetControl(TargetAction.PLAY))
        deck.at(100_400)

        assertEquals(listOf(160_000L), receiver.seeks)
    }

    private fun live(id: String): BackupItem = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("chan"),
            "Live $id",
            publishedAt = null,
            duration = null,
            contentKind = MediaContentKind.LIVE,
        ),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    ).toBackup()

    private companion object {
        const val LENGTH_MS = 600_000L
        const val TICK_MS = 500L
    }
}
