package com.dewijones92.totum.screens

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.ItemShield
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.withArtworkFrom
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.cast.ScreenRowPlayed
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.edit
import com.dewijones92.totum.ui.common.lengthChipText
import com.dewijones92.totum.ui.common.mediaItemFacts
import com.dewijones92.totum.ui.common.withLearnedLength
import com.dewijones92.totum.video.LivePhase
import com.dewijones92.totum.video.LiveState
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class PhoneScreenQueueTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val at = Instant.parse("2026-12-22T12:00:00Z")
    private var clock = at
    private val states = MutableStateFlow<Map<MediaItemId, PlayState>>(emptyMap())
    private val shieldState = MutableStateFlow(0)
    private val learned = MutableStateFlow<Map<String, Duration>>(emptyMap())
    private val live = MutableStateFlow<Map<String, LiveState>>(emptyMap())
    private val showArt = HttpUrl.of("https://feed.test/show.jpg")
    private val artwork = MutableStateFlow(mapOf(SourceId("feed") to showArt))

    private class HeldLookup : YtDlpEngine by FakeYtDlpEngine() {
        val mayAnswer = CompletableDeferred<Unit>()
        var asked = 0
            private set

        override suspend fun extract(url: HttpUrl): ExtractionResult {
            asked++
            mayAnswer.await()
            return ExtractionResult.Success(FakeYtDlpEngine.sampleMetadata(VIDEO_ID))
        }
    }

    private fun queue(
        on: FakePlaybackController = controller,
        engine: YtDlpEngine = FakeYtDlpEngine(),
    ) = PlaybackQueue(
        controller = on,
        launcher = VideoPlaybackLauncher(
            VideoResolver(engine, SkipSegmentSource { emptyList() }),
            on,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        scope = CoroutineScope(dispatcher),
    )

    private fun episode(
        n: Int,
        length: Duration? = 42.minutes,
        picture: Boolean = true,
        kind: MediaContentKind = MediaContentKind.STANDARD,
    ) = PlayableItem(
        item = MediaItem(
            id = MediaItemId("ep:$n"),
            sourceId = SourceId("feed"),
            title = "Episode $n",
            publishedAt = at.minusSeconds(86_400L * n),
            duration = length,
            mediaUrl = HttpUrl.of("https://feed.test/ep$n.mp3"),
            thumbnailUrl = HttpUrl.of("https://feed.test/ep$n.jpg").takeIf { picture },
            author = "The Show",
            contentKind = kind,
        ),
        handle = PlayHandle.Podcast(audioUrl = HttpUrl.of("https://feed.test/ep$n.mp3")),
    )

    private fun video() = PlayableItem(
        item = MediaItem(
            id = MediaItemId(VIDEO_ID),
            sourceId = SourceId("youtube"),
            title = "A video to look up",
            publishedAt = null,
            duration = null,
            mediaUrl = null,
        ),
        handle = PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$VIDEO_ID")),
    )

    private fun TestScope.waitingToStart(engine: YtDlpEngine): Pair<PlaybackQueue, PhoneScreenQueue> {
        val queue = queue(engine = engine)
        val screens = PhoneScreenQueue(queue, sources(), CoroutineScope(dispatcher), now = { clock }, work = dispatcher)
        queue.enqueue(video())
        advanceUntilIdle()
        return queue to screens
    }

    private fun sources() = ScreenRowSources(
        playStates = states,
        shieldChanges = shieldState,
        learnedLengths = learned,
        live = live,
        sourceArtwork = artwork,
    )

    private fun TestScope.loaded(
        count: Int,
        shield: ItemShield? = null,
        items: List<PlayableItem> = (0 until count).map { episode(it) },
    ): Pair<PlaybackQueue, PhoneScreenQueue> {
        val queue = queue()
        val screens = if (shield == null) {
            PhoneScreenQueue(queue, sources(), CoroutineScope(dispatcher), now = { at }, work = dispatcher)
        } else {
            PhoneScreenQueue(queue, sources(), CoroutineScope(dispatcher), shield, now = { at }, work = dispatcher)
        }
        queue.playAll(items)
        advanceUntilIdle()
        return queue to screens
    }

    @Test
    fun `the page around what plays starts a few rows before it, marks it, and never sends the whole queue`() =
        runTest(dispatcher) {
            val (queue, screens) = loaded(DEWIS_QUEUE)
            queue.jumpTo(4_000)
            advanceUntilIdle()

            val page = screens.page(from = null, count = 40)

            assertEquals(DEWIS_QUEUE, page.total)
            assertEquals(4_000, page.current)
            assertEquals(3_995, page.from)
            assertEquals(40, page.rows.size)
            assertEquals(listOf(4_000), page.rows.filter { it.current }.map { it.position })
            assertEquals("ep:4000", page.rows.single { it.current }.key)
        }

    @Test
    fun `a page asked for from a row runs to the end of the queue and no further`() = runTest(dispatcher) {
        val (_, screens) = loaded(DEWIS_QUEUE)

        val tail = screens.page(from = DEWIS_QUEUE - 9, count = 40)
        val past = screens.page(from = DEWIS_QUEUE + 5, count = 40)

        assertEquals((DEWIS_QUEUE - 9 until DEWIS_QUEUE).toList(), tail.rows.map { it.position })
        assertTrue(past.rows.isEmpty())
        assertEquals(DEWIS_QUEUE, past.from)
    }

    @Test
    fun `a row's title goes through the shield, its picture is blurred as in the app, its facts are the app's`() =
        runTest(dispatcher) {
            val shield = object : ItemShield {
                override fun face(item: MediaItem): ItemFace =
                    if (item.id.value == "ep:1") {
                        ItemFace("🛡️ Result hidden", item.thumbnailUrl, null, blurThumbnail = true, shielded = true)
                    } else {
                        ItemFace(item.title, item.thumbnailUrl, item.duration)
                    }
            }
            val (queue, screens) = loaded(3, shield)

            val rows = screens.page(from = 0, count = 3).rows

            assertEquals(listOf("Episode 0", "🛡️ Result hidden", "Episode 2"), rows.map { it.title })
            assertEquals(listOf(false, true, false), rows.map { it.blurred })
            assertEquals("https://feed.test/ep1.jpg", rows[1].thumbnail)
            assertNull("a shielded row's length could give the result away", rows[1].length)
            assertEquals("https://feed.test/ep0.jpg", rows[0].thumbnail)
            assertEquals("42:00", rows[0].length)
            val first = queue.state.value.entries[0].item
            assertEquals(mediaItemFacts(first.item, first.pillar, at), rows[0].facts)
            assertTrue(rows[0].facts.toString(), rows[0].facts.any { "The Show" in it })
        }

    @Test
    fun `a learned length and an episode with only its show's picture come out as the Queue tab shows them`() =
        runTest(dispatcher) {
            val items = listOf(
                episode(0, length = null),
                episode(1, picture = false),
                episode(2, length = 1.hours, kind = MediaContentKind.LIVE),
            )
            learned.value = mapOf("ep:0" to 1.hours + 2.minutes + 3.seconds)
            val (_, screens) = loaded(3, items = items)

            val rows = screens.page(from = 0, count = 3).rows

            assertEquals("the learned length", "1:02:03", rows[0].length)
            assertEquals("the show's picture", showArt.value, rows[1].thumbnail)
            assertNull("a live item has no length chip", rows[2].length)
            val tab = items.map { playable ->
                val item = playable.item
                val face = ItemFace(
                    item.title,
                    item.thumbnailUrl,
                    item.duration
                ).withLearnedLength(learned.value[item.id.value])
                lengthChipText(face, live = item.contentKind == MediaContentKind.LIVE) to
                    item.withArtworkFrom(mapOf(SourceId("feed") to showArt)).thumbnailUrl?.value
            }
            assertEquals(tab, rows.map { it.length to it.thumbnail })
        }

    @Test
    fun `each row says whether it was played, part played or not yet`() = runTest(dispatcher) {
        val (_, screens) = loaded(3)
        states.value = mapOf(
            MediaItemId("ep:0") to PlayState.Played,
            MediaItemId("ep:1") to PlayState.InProgress(60_000, 2_520_000),
        )

        val rows = screens.page(from = 0, count = 3).rows

        assertEquals(
            listOf(ScreenRowPlayed.PLAYED, ScreenRowPlayed.PART, ScreenRowPlayed.UNPLAYED),
            rows.map { it.played },
        )
    }

    @Test
    fun `the version moves when a row is marked played or a title is made safe, not on every progress save`() =
        runTest(dispatcher) {
            val (_, screens) = loaded(5)
            states.value = mapOf(MediaItemId("ep:1") to PlayState.InProgress(60_000, 2_520_000))
            advanceUntilIdle()
            val partPlayed = screens.version()

            states.value = mapOf(MediaItemId("ep:1") to PlayState.InProgress(90_000, 2_520_000))
            advanceUntilIdle()
            val afterASave = screens.version()
            states.value = mapOf(MediaItemId("ep:1") to PlayState.Played)
            advanceUntilIdle()
            val afterPlayed = screens.version()
            shieldState.value = 1
            advanceUntilIdle()
            val afterShield = screens.version()

            assertEquals("a progress save within part played", partPlayed, afterASave)
            assertTrue("✅ Played did not move the version from $afterASave", afterPlayed > afterASave)
            assertTrue("a safe title did not move the version from $afterPlayed", afterShield > afterPlayed)
        }

    @Test
    fun `the version moves when a length is learned and when a show's picture arrives, so the page reads them`() =
        runTest(dispatcher) {
            artwork.value = emptyMap()
            val (_, screens) = loaded(2, items = listOf(episode(0, length = null), episode(1, picture = false)))
            val before = screens.page(from = 0, count = 2)

            learned.value = mapOf("ep:0" to 5.minutes)
            advanceUntilIdle()
            val afterLength = screens.page(from = 0, count = 2)
            artwork.value = mapOf(SourceId("feed") to showArt)
            advanceUntilIdle()
            val afterPicture = screens.page(from = 0, count = 2)

            assertEquals(listOf(null, null), listOf(before.rows[0].length, before.rows[1].thumbnail))
            assertTrue("a learned length did not move the version", afterLength.version > before.version)
            assertEquals("5:00", afterLength.rows[0].length)
            assertTrue("a show's picture did not move the version", afterPicture.version > afterLength.version)
            assertEquals(showArt.value, afterPicture.rows[1].thumbnail)
        }

    @Test
    fun `the version moves when a stream goes live or ends, not when it is only seen live again`() =
        runTest(dispatcher) {
            val (_, screens) = loaded(2)
            fun seen(phase: LivePhase, atMs: Long) {
                live.value = mapOf(VIDEO_ID to LiveState(VIDEO_ID, phase, null, "", firstSeenMs = 0, lastSeenMs = atMs))
                advanceUntilIdle()
            }
            val before = screens.version()

            seen(LivePhase.LIVE, atMs = 1)
            val afterLive = screens.version()
            seen(LivePhase.LIVE, atMs = 2)
            val seenAgain = screens.version()
            seen(LivePhase.ENDED, atMs = 3)
            val afterTheEnd = screens.version()

            assertTrue("going live did not move the version from $before", afterLive > before)
            assertEquals("only seen again", afterLive, seenAgain)
            assertTrue("the end did not move the version from $seenAgain", afterTheEnd > seenAgain)
        }

    @Test
    fun `a tapped row plays through the queue's row jump, ending as a tap on that row in the Queue tab does`() =
        runTest(dispatcher) {
            val (queue, screens) = loaded(300)
            val tabController = FakePlaybackController()
            val tabQueue = queue(tabController)
            tabQueue.playAll((0 until 300).map { episode(it) })
            advanceUntilIdle()
            tabQueue.jumpTo(217, expected = MediaItemId("ep:217"))
            advanceUntilIdle()

            assertNull(screens.play(217, "ep:217"))
            advanceUntilIdle()

            assertEquals(217, queue.state.value.currentIndex)
            assertEquals("ep:217", controller.played.last())
            assertEquals(tabQueue.state.value.currentIndex, queue.state.value.currentIndex)
            assertEquals(tabQueue.state.value.anchor, queue.state.value.anchor)
            assertEquals(tabController.played, controller.played)
        }

    @Test
    fun `a row that moved since the page read it still plays the item the page showed`() = runTest(dispatcher) {
        val (queue, screens) = loaded(30)
        queue.removeAt(29)
        queue.edit(QueueEdit.MoveToEdge(listOf("ep:20"), top = true))
        advanceUntilIdle()

        assertNull(screens.play(20, "ep:20"))
        advanceUntilIdle()

        assertEquals("ep:20", controller.played.last())
        assertEquals(0, queue.state.value.currentIndex)
    }

    @Test
    fun `a row that moves between the tap and the jump still plays the item tapped`() = runTest(dispatcher) {
        val (queue, screens) = loaded(30)

        assertNull(screens.play(20, "ep:20"))
        queue.removeAt(3)
        advanceUntilIdle()

        assertEquals("ep:20", controller.played.last())
        assertEquals(19, queue.state.value.currentIndex)
    }

    @Test
    fun `a Queue tab tap on a row that moved before the jump still plays the row tapped`() = runTest(dispatcher) {
        val (queue, _) = loaded(30)

        queue.jumpTo(20, expected = MediaItemId("ep:20"))
        queue.removeAt(3)
        advanceUntilIdle()

        assertEquals("ep:20", controller.played.last())
    }

    @Test
    fun `a row that left the queue is refused in words and nothing plays`() = runTest(dispatcher) {
        val (_, screens) = loaded(5)
        val before = controller.played.toList()

        val refusal = screens.play(3, "ep:999")
        advanceUntilIdle()

        assertEquals("that item is no longer in the queue", refusal)
        assertEquals(before, controller.played.toList())
    }

    @Test
    fun `play with nothing loaded starts the queue's current item, and an empty queue says so`() =
        runTest(dispatcher) {
            val (queue, screens) = loaded(5)
            queue.jumpTo(3)
            advanceUntilIdle()
            val (_, empty) = loaded(0)
            val before = controller.played.size

            assertNull(screens.startCurrent())
            advanceUntilIdle()
            val refusal = empty.startCurrent()

            assertEquals("ep:3", controller.played.drop(before).single())
            assertNotNull(refusal)
            assertTrue(refusal!!, "queue" in refusal && "empty" in refusal)
        }

    @Test
    fun `a second play while the first start is still in flight starts nothing more, and a later one does`() =
        runTest(dispatcher) {
            val (queue, screens) = loaded(5)
            queue.jumpTo(3)
            advanceUntilIdle()
            val before = controller.played.size

            assertNull(screens.startCurrent())
            assertNull(screens.startCurrent())
            advanceUntilIdle()
            val whileInFlight = controller.played.drop(before)
            assertNull(screens.startCurrent())
            advanceUntilIdle()

            assertEquals(listOf("ep:3"), whileInFlight)
            assertEquals(listOf("ep:3", "ep:3"), controller.played.drop(before))
        }

    @Test
    fun `a second play while the current video is still being looked up starts nothing more`() =
        runTest(dispatcher) {
            val lookup = HeldLookup()
            val (queue, screens) = waitingToStart(lookup)
            val before = queue.plays

            assertNull(screens.startCurrent())
            advanceUntilIdle()
            val lookupsBeforeTheSecond = lookup.asked
            val playedBeforeTheSecond = controller.played.toList()
            assertNull(screens.startCurrent())
            advanceUntilIdle()
            val starts = queue.plays - before
            lookup.mayAnswer.complete(Unit)
            advanceUntilIdle()

            assertEquals("the lookup is running", 1, lookupsBeforeTheSecond)
            assertEquals("nothing plays until it answers", emptyList<String>(), playedBeforeTheSecond)
            assertEquals("starts of the queue", 1L, starts)
            assertEquals(listOf(VIDEO_ID), controller.played.toList())
        }

    @Test
    fun `a start that never ends stops holding back play after 25 seconds`() = runTest(dispatcher) {
        val lookup = HeldLookup()
        val (queue, screens) = waitingToStart(lookup)
        val before = queue.plays

        assertNull(screens.startCurrent())
        advanceUntilIdle()
        clock = at.plusSeconds(24)
        assertNull(screens.startCurrent())
        advanceUntilIdle()
        val startsAfter24s = queue.plays - before
        clock = at.plusSeconds(25)
        assertNull(screens.startCurrent())
        advanceUntilIdle()
        val startsAfter25s = queue.plays - before
        lookup.mayAnswer.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(1L, 2L), listOf(startsAfter24s, startsAfter25s))
        assertEquals("the later start takes over, so it plays once", listOf(VIDEO_ID), controller.played.toList())
    }

    @Test
    fun `a screen is told that something is coming for as long as the queue looks the next one up`() =
        runTest(dispatcher) {
            val lookup = HeldLookup()
            val queue = queue(engine = lookup)
            val screens =
                PhoneScreenQueue(queue, sources(), CoroutineScope(dispatcher), now = { at }, work = dispatcher)
            queue.playAll(listOf(episode(0), video()))
            advanceUntilIdle()
            val before = screens.nextIsComing()

            val next = launch { queue.playNextInQueue() }
            advanceTimeBy(LONGER_THAN_A_TV_WAITS_MS)
            val meanwhile = screens.nextIsComing()
            lookup.mayAnswer.complete(Unit)
            next.join()
            advanceUntilIdle()

            assertEquals(listOf(false, true, false), listOf(before, meanwhile, screens.nextIsComing()))
            assertEquals(VIDEO_ID, controller.played.last())
        }

    @Test
    fun `the version moves when the queue changes, so a page knows to read it again`() = runTest(dispatcher) {
        val (queue, screens) = loaded(5)
        val before = screens.version()

        queue.jumpTo(3)
        advanceUntilIdle()

        assertTrue("version ${screens.version()} did not move from $before", screens.version() > before)
        assertEquals(screens.version(), screens.page(null, 1).version)
    }

    @Test
    fun `a queue that changes while its rows are being read leaves the page an older version, so it reads again`() =
        runTest(dispatcher) {
            var duringTheRead: (() -> Unit)? = null
            val shield = object : ItemShield {
                override fun face(item: MediaItem): ItemFace {
                    duringTheRead?.also { duringTheRead = null }?.invoke()
                    return ItemFace(item.title, item.thumbnailUrl, item.duration)
                }
            }
            val (queue, screens) = loaded(5, shield)
            duringTheRead = {
                queue.jumpTo(3)
                dispatcher.scheduler.advanceUntilIdle()
            }

            val caughtOut = screens.page(from = 0, count = 5)
            val again = screens.page(from = 0, count = 5)

            assertEquals("the rows are from before the change", 0, caughtOut.current)
            assertTrue(
                "old rows were sent as version ${caughtOut.version}, the newest",
                screens.version() > caughtOut.version,
            )
            assertEquals(3, again.current)
            assertEquals(screens.version(), again.version)
        }

    private companion object {
        const val DEWIS_QUEUE = 6_869
        const val VIDEO_ID = "vvvvvvvvvvv"
        const val LONGER_THAN_A_TV_WAITS_MS = 45_000L
    }
}
